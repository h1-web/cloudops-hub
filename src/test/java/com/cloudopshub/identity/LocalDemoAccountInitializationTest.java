package com.cloudopshub.identity;

import java.util.Map;

import com.cloudopshub.CloudopsHubApplication;
import com.cloudopshub.identity.mapper.PlatformUserCredentialMapper;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.tenant.entity.Tenant;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.mapper.TenantMapper;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfSystemProperty(named = "cloudops.demo.init", matches = "true")
@EnabledIfSystemProperty(named = "cloudops.mysql.integration", matches = "true")
class LocalDemoAccountInitializationTest {
	private static final String LOCAL_TEST_URL = "jdbc:mysql://127.0.0.1:3306/cloudops_hub_test";
	private static final String LOCAL_TEST_ACCOUNT = "cloudops_hub_test_app";
	private static final String DEMO_USERNAME = "cloudops-demo";

	@Test
	void createsDemoUserWithTwoMemberships() {
		if (!LOCAL_TEST_URL.equals(System.getenv("CLOUDOPS_MYSQL_IT_URL"))
				|| !LOCAL_TEST_ACCOUNT.equals(System.getenv("CLOUDOPS_MYSQL_IT_USERNAME"))) {
			throw new IllegalStateException("Demo initialization only accepts the local CloudOps Hub test database and account");
		}
		String databasePassword = requiredSecret("CLOUDOPS_MYSQL_IT_PASSWORD");
		String demoPassword = requiredSecret("CLOUDOPS_DEMO_PASSWORD");
		Map<String, Object> database = Map.of(
				"spring.datasource.url", LOCAL_TEST_URL,
				"spring.datasource.username", LOCAL_TEST_ACCOUNT,
				"spring.datasource.password", databasePassword,
				"spring.flyway.url", LOCAL_TEST_URL,
				"spring.flyway.user", LOCAL_TEST_ACCOUNT,
				"spring.flyway.password", databasePassword);

		try (ConfigurableApplicationContext context = new SpringApplicationBuilder(CloudopsHubApplication.class)
				.web(WebApplicationType.NONE)
				.initializers(app -> app.getEnvironment().getPropertySources()
						.addFirst(new MapPropertySource("isolatedDemoDatabase", database)))
				.run()) {
			String hash = context.getBean(PasswordEncoder.class).encode(demoPassword);
			var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
			transaction.executeWithoutResult(status -> {
				long userId = context.getBean(PlatformUserService.class).createUser(DEMO_USERNAME).getId();
				context.getBean(PlatformUserCredentialMapper.class).insert(userId, hash);
				TenantMapper tenants = context.getBean(TenantMapper.class);
				long companyA = createTenant(tenants, "day7-demo-a", "演示甲公司");
				long companyB = createTenant(tenants, "day7-demo-b", "演示乙公司");
				createTenant(tenants, "day7-demo-c", "演示丙公司");
				TenantMemberService members = context.getBean(TenantMemberService.class);
				members.addMember(companyA, userId, TenantRole.ADMIN);
				members.addMember(companyB, userId, TenantRole.MEMBER);
			});
		}
	}

	private static String requiredSecret(String name) {
		String secret = System.getenv(name);
		if (secret == null || secret.isBlank()) {
			throw new IllegalStateException("Missing required environment variable " + name);
		}
		return secret;
	}

	private static long createTenant(TenantMapper mapper, String code, String name) {
		Tenant tenant = new Tenant();
		tenant.setCode(code);
		tenant.setDisplayName(name);
		mapper.insert(tenant);
		return tenant.getId();
	}
}
