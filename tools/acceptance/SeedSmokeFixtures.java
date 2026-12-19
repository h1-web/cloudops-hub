import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import com.cloudopshub.CloudopsHubApplication;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.Status;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.VmInstanceSnapshot;
import com.cloudopshub.cloudaccount.service.CloudAccountService;
import com.cloudopshub.identity.mapper.PlatformUserCredentialMapper;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.inventory.service.CloudResourceImportService;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.service.TenantMemberService;
import com.cloudopshub.tenant.service.TenantService;
import org.flywaydb.core.Flyway;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

public final class SeedSmokeFixtures {
    private static final Pattern TARGET = Pattern.compile(
            "jdbc:mysql://127\\.0\\.0\\.1:([1-9][0-9]{0,4})/(cloudops_(?:day21_e2e|demo|e2e|bench)_[a-f0-9]{8,16})");
    private static final String OPTIONS =
            "?sslMode=DISABLED&allowPublicKeyRetrieval=true&connectTimeout=5000&socketTimeout=15000";
    private static final List<String> VERSIONS = IntStream.rangeClosed(1, 14)
            .mapToObj(Integer::toString).toList();
    private static final String PAGE_ACCOUNT = "smoke-page";
    private static final String PAGE_REGION = "smoke-fixture";

    private SeedSmokeFixtures() {
    }

    public static void main(String[] args) {
        String stage = "configuration";
        try {
            require(args.length == 1 && List.of("seed", "serve", "verify-demo").contains(args[0]), "invalid-mode");
            var config = Config.read();
            stage = "database-preflight";
            if (args[0].equals("seed")) {
                seed(config);
                System.out.println("SMOKE_SEED_OK");
            } else if (args[0].equals("verify-demo")) {
                require(config.schema.startsWith("cloudops_demo_"), "demo-schema-required");
                verifyDemo(config);
                System.out.println("DEMO_SCHEMA_OK");
            } else {
                require(config.schema.startsWith("cloudops_day21_e2e_") || config.schema.startsWith("cloudops_e2e_")
                        || config.schema.startsWith("cloudops_bench_"),
                        "smoke-schema-required");
                serve(config);
                System.out.println("SMOKE_SERVER_READY");
            }
        } catch (Rejected error) {
            System.err.println("SMOKE_JAVA_FAILURE " + error.code);
            System.exit(1);
        } catch (Exception error) {
            System.err.println("SMOKE_JAVA_FAILURE " + stage + " " + error.getClass().getSimpleName());
            System.exit(1);
        }
    }

    private static void seed(Config config) throws Exception {
        var migration = new Login(env("CLOUDOPS_SMOKE_FLYWAY_USER"), env("CLOUDOPS_SMOKE_FLYWAY_PASSWORD"));
        require(!migration.user.equals(config.runtime.user), "migration-and-runtime-must-differ");
        try (var lock = verifiedConnection(config, migration, true);
                var runtime = verifiedConnection(config, config.runtime, false)) {
            try (var query = lock.prepareStatement("SELECT GET_LOCK(?, 0)")) {
                query.setString(1, "cloudops-smoke:" + config.schema);
                try (var rows = query.executeQuery()) {
                    require(rows.next() && rows.getInt(1) == 1, "schema-is-already-in-use");
                }
            }
            try (var query = runtime.prepareStatement(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()");
                    var rows = query.executeQuery()) {
                require(rows.next() && rows.getLong(1) == 0, "schema-must-be-empty");
            }
            try (var context = application(config, migration, 0)) {
                require(context.getBean(Flyway.class).info().pending().length == 0, "pending-migrations");
                verifyVersions(context, config);
                var fixture = new TransactionTemplate(context.getBean(PlatformTransactionManager.class))
                        .execute(status -> createFixtures(context, config));
                Files.writeString(Path.of(env("CLOUDOPS_SMOKE_FIXTURE_FILE")),
                        new ObjectMapper().writeValueAsString(Objects.requireNonNull(fixture)));
            }
        }
    }

    private static void serve(Config config) throws Exception {
        try (var connection = verifiedConnection(config, config.runtime, false)) {
            verifyFixtures(config, connection);
        }
        var port = Integer.parseInt(env("CLOUDOPS_SMOKE_APP_PORT"));
        require(validPort(port), "invalid-application-port");
        var context = application(config, null, port);
        try {
            verifyVersions(context, config);
            Files.writeString(Path.of(env("CLOUDOPS_SMOKE_READY_FILE")), "ready");
        } catch (Exception error) {
            context.close();
            throw error;
        }
    }

    private static void verifyDemo(Config config) throws SQLException {
        try (var connection = verifiedConnection(config, config.runtime, false)) {
            connection.setReadOnly(true);
            verifyFixtures(config, connection);
            try (var query = connection.prepareStatement(
                    "SELECT version, success FROM flyway_schema_history ORDER BY installed_rank");
                    var rows = query.executeQuery()) {
                var versions = new ArrayList<String>();
                while (rows.next()) {
                    require(rows.getBoolean(2), "invalid-flyway-history");
                    versions.add(rows.getString(1));
                }
                require(VERSIONS.equals(versions), "invalid-flyway-history");
            }
        }
    }

    private static void verifyFixtures(Config config, Connection connection) throws SQLException {
        try (var query = connection.prepareStatement("SELECT COUNT(*) FROM tenant WHERE code IN (?, ?)")) {
            query.setString(1, config.tenantCode("a"));
            query.setString(2, config.tenantCode("b"));
            try (var rows = query.executeQuery()) {
                require(rows.next() && rows.getInt(1) == 2, "current-run-fixtures-missing");
            }
        }
    }

    private static ConfigurableApplicationContext application(Config config, Login migration, int port) {
        var values = new java.util.HashMap<String, Object>();
        values.put("spring.datasource.url", config.url);
        values.put("spring.datasource.username", config.runtime.user);
        values.put("spring.datasource.password", config.runtime.password);
        if (migration != null) {
            values.put("spring.flyway.url", config.url);
            values.put("spring.flyway.user", migration.user);
            values.put("spring.flyway.password", migration.password);
        }
        return new SpringApplicationBuilder(CloudopsHubApplication.class)
                .web(port == 0 ? WebApplicationType.NONE : WebApplicationType.SERVLET)
                .initializers(context -> context.getEnvironment().getPropertySources()
                        .addFirst(new MapPropertySource("smoke-database", values)))
                .run("--spring.config.location=classpath:/",
                        "--spring.main.banner-mode=off", "--spring.main.log-startup-info=false",
                        "--logging.level.root=OFF", "--mybatis-plus.global-config.banner=false",
                        "--spring.flyway.clean-disabled=true", "--spring.flyway.enabled=" + (migration != null),
                        "--cloudops.sync.execution.enabled=" + (port != 0),
                        "--server.address=127.0.0.1", "--server.port=" + port,
                        "--server.servlet.session.cookie.secure=false");
    }

    private static void verifyVersions(ConfigurableApplicationContext context, Config config) {
        var jdbc = context.getBean(JdbcTemplate.class);
        require(config.schema.equals(jdbc.queryForObject("SELECT DATABASE()", String.class)), "application-schema-mismatch");
        var versions = jdbc.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = 1 ORDER BY installed_rank", String.class);
        var total = jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history", Integer.class);
        require(VERSIONS.equals(versions) && Integer.valueOf(VERSIONS.size()).equals(total), "invalid-flyway-history");
    }

    private static Fixture createFixtures(ConfigurableApplicationContext context, Config config) {
        var users = context.getBean(PlatformUserService.class);
        var credentials = context.getBean(PlatformUserCredentialMapper.class);
        var encoder = context.getBean(PasswordEncoder.class);
        var tenants = context.getBean(TenantService.class);
        var members = context.getBean(TenantMemberService.class);
        var accounts = context.getBean(CloudAccountService.class);
        var resources = context.getBean(CloudResourceImportService.class);

        String nameA = "smoke-a-" + config.runId;
        String nameB = "smoke-b-" + config.runId;
        long a = users.createUser(nameA).getId();
        long b = users.createUser(nameB).getId();
        require(credentials.insert(a, encoder.encode(env("CLOUDOPS_SMOKE_LOGIN_A"))) == 1, "fixture-credential-write");
        require(credentials.insert(b, encoder.encode(env("CLOUDOPS_SMOKE_LOGIN_B"))) == 1, "fixture-credential-write");
        long alpha = tenants.createTenant(config.tenantCode("a"), "冒烟甲企业", b).getId();
        long beta = tenants.createTenant(config.tenantCode("b"), "冒烟乙企业", b).getId();
        members.addMember(alpha, a, TenantRole.ADMIN);
        members.addMember(beta, a, TenantRole.MEMBER);
        long pageAccount = accounts.registerMockAccount(alpha, a, PAGE_ACCOUNT, "分页夹具账号").getId();
        var seen = Instant.now().truncatedTo(ChronoUnit.MICROS);
        var snapshots = IntStream.rangeClosed(1, 19).mapToObj(number ->
                new VmInstanceSnapshot("smoke-vm-" + number, "分页夹具主机 " + number,
                        PAGE_REGION, Status.RUNNING, seen)).toList();
        resources.writeVmInstancesInTransaction(alpha, pageAccount, snapshots);
        return new Fixture(Long.toString(alpha), Long.toString(beta), Long.toString(pageAccount),
                Map.of("A", new User(nameA, Long.toString(a)), "B", new User(nameB, Long.toString(b))));
    }

    private static Connection verifiedConnection(Config config, Login login, boolean migration) throws SQLException {
        var connection = DriverManager.getConnection(config.url, login.user, login.password);
        boolean accepted = false;
        try {
            boolean partialRevokes;
            try (var statement = connection.createStatement();
                    var rows = statement.executeQuery("""
                            SELECT DATABASE(), @@port, @@server_uuid, @@datadir, VERSION(), CURRENT_USER(), @@partial_revokes
                            """)) {
                require(rows.next() && config.schema.equals(rows.getString(1)) && config.port == rows.getInt(2)
                        && config.serverUuid.equalsIgnoreCase(rows.getString(3))
                        && normalizePath(config.dataDir).equalsIgnoreCase(normalizePath(rows.getString(4)))
                        && rows.getString(5).matches("8\\.0\\.42(?:-.*)?")
                        && (login.user + "@127.0.0.1").equals(rows.getString(6)), "server-or-account-mismatch");
                partialRevokes = rows.getBoolean(7);
            }
            verifyGrants(connection, config.schema, partialRevokes, migration);
            accepted = true;
        } finally {
            if (!accepted) {
                connection.close();
            }
        }
        return connection;
    }

    private static void verifyGrants(Connection connection, String schema, boolean partialRevokes, boolean migration)
            throws SQLException {
        String exactSchema = partialRevokes ? schema : schema.replace("_", "\\_");
        String grantTarget = " ON `" + exactSchema + "`.* TO ";
        var expected = migration ? Set.of("SELECT", "INSERT", "UPDATE", "CREATE", "ALTER", "INDEX", "REFERENCES")
                : Set.of("SELECT", "INSERT", "UPDATE");
        int schemaGrants = 0;
        try (var statement = connection.createStatement(); var rows = statement.executeQuery("SHOW GRANTS")) {
            while (rows.next()) {
                String grant = rows.getString(1);
                if (grant.startsWith("GRANT USAGE ON *.* TO ") && !grant.contains(" WITH GRANT OPTION")) {
                    continue;
                }
                int split = grant.indexOf(grantTarget);
                require(grant.startsWith("GRANT ") && split > 6 && !grant.contains(" WITH GRANT OPTION"),
                        "unexpected-database-grant");
                require(Set.of(grant.substring(6, split).split(", ")).equals(expected), "unexpected-database-privilege");
                schemaGrants++;
            }
        }
        require(schemaGrants == 1, "schema-grant-required");
    }

    private static String normalizePath(String path) {
        return Path.of(path).toAbsolutePath().normalize().toString();
    }

    private static boolean validPort(int port) {
        return port > 0 && port <= 65535;
    }

    private static String env(String name) {
        String value = System.getenv(name);
        require(value != null && !value.isBlank(), "missing-environment-setting");
        return value;
    }

    private static void require(boolean condition, String code) {
        if (!condition) {
            throw new Rejected(code);
        }
    }

    private record Config(String url, int port, String schema, String serverUuid, String dataDir,
            String runId, Login runtime) {
        private static Config read() {
            String url = env("CLOUDOPS_SMOKE_DB_URL");
            var matcher = TARGET.matcher(url);
            require(matcher.matches(), "invalid-dedicated-database-url");
            int port = Integer.parseInt(matcher.group(1));
            String runId = env("CLOUDOPS_SMOKE_RUN_ID");
            String uuid = env("CLOUDOPS_SMOKE_DB_SERVER_UUID");
            require(validPort(port) && runId.matches("[a-f0-9]{12}")
                    && uuid.matches("(?i)[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}"), "invalid-run-identity");
            return new Config(url + OPTIONS, port, matcher.group(2), uuid, env("CLOUDOPS_SMOKE_DB_DATADIR"),
                    runId, new Login(env("CLOUDOPS_SMOKE_DB_USER"), env("CLOUDOPS_SMOKE_DB_PASSWORD")));
        }

        private String tenantCode(String suffix) {
            return "smoke-" + runId + "-" + suffix;
        }
    }

    private record Login(String user, String password) {
    }

    private record User(String username, String userId) {
    }

    private record Fixture(String alpha, String beta, String pageAccountId, Map<String, User> users) {
    }

    private static final class Rejected extends RuntimeException {
        private final String code;

        private Rejected(String code) {
            this.code = code;
        }
    }
}
