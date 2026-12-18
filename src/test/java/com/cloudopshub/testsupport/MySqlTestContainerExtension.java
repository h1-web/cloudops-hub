package com.cloudopshub.testsupport;

import java.util.Arrays;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Auto-registered JUnit extension (via {@code META-INF/services}) that starts one MySQL 8
 * container for the whole test JVM when a class uses the {@code mysql-it} profile and
 * {@code CLOUDOPS_MYSQL_IT_*} is not supplied. Existing environment variables keep precedence so
 * the documented local and CI acceptance flows continue to work against a pre-provisioned database.
 *
 * <p>The container URL/user/password are published as the same {@code CLOUDOPS_MYSQL_IT_*}
 * system properties that {@code application-mysql-it.properties} resolves via {@code ${...}}.
 */
public class MySqlTestContainerExtension implements BeforeAllCallback {

	private static final String ENV_URL = "CLOUDOPS_MYSQL_IT_URL";
	private static final String ENV_USERNAME = "CLOUDOPS_MYSQL_IT_USERNAME";
	private static final String ENV_PASSWORD = "CLOUDOPS_MYSQL_IT_PASSWORD";
	private static MySQLContainer container;

	@Override
	public void beforeAll(ExtensionContext context) {
		if (!usesMysqlItProfile(context) || System.getenv(ENV_URL) != null) {
			return;
		}
		start();
	}

	private static boolean usesMysqlItProfile(ExtensionContext context) {
		ActiveProfiles profiles = context.getRequiredTestClass().getAnnotation(ActiveProfiles.class);
		return profiles != null && Arrays.asList(profiles.value()).contains("mysql-it");
	}

	void startForTest() {
		start();
	}

	private static synchronized void start() {
		if (container != null) {
			return;
		}
		MySQLContainer candidate = new MySQLContainer("mysql:8.0.42")
				.withDatabaseName("cloudops_hub_it")
				.withUsername("cloudops")
				.withPassword("cloudops");
		try {
			candidate.start();
		} catch (RuntimeException exception) {
			throw new IllegalStateException(
					"Cannot start Testcontainers MySQL. Either set CLOUDOPS_MYSQL_IT_URL, "
							+ "CLOUDOPS_MYSQL_IT_USERNAME and CLOUDOPS_MYSQL_IT_PASSWORD, "
							+ "or run a Docker daemon.", exception);
		}
		container = candidate;
		Runtime.getRuntime().addShutdownHook(new Thread(candidate::stop, "testcontainers-mysql-stop"));
		System.setProperty(ENV_URL, container.getJdbcUrl());
		System.setProperty(ENV_USERNAME, container.getUsername());
		System.setProperty(ENV_PASSWORD, container.getPassword());
	}
}
