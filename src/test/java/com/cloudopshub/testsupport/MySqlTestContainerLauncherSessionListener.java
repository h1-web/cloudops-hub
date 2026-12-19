package com.cloudopshub.testsupport;

import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Starts one MySQL 8 container for the whole test JVM when {@code CLOUDOPS_MYSQL_IT_*} is not
 * supplied and {@code -Dcloudops.mysql.integration=true} is set.
 *
 * <p>Registered via {@code META-INF/services/org.junit.platform.launcher.LauncherSessionListener}.
 * A launcher-session listener runs before any test context is created, unlike a
 * {@code BeforeAllCallback} registered through ServiceLoader, which runs after the declarative
 * {@code SpringExtension} and is therefore too late for the datasource URL to resolve.
 *
 * <p>The container URL/user/password are published as the same {@code CLOUDOPS_MYSQL_IT_*}
 * system properties that {@code application-mysql-it.properties} resolves via {@code ${...}}.
 */
public class MySqlTestContainerLauncherSessionListener implements LauncherSessionListener {

	private static final String ENV_URL = "CLOUDOPS_MYSQL_IT_URL";
	private static final String ENV_USERNAME = "CLOUDOPS_MYSQL_IT_USERNAME";
	private static final String ENV_PASSWORD = "CLOUDOPS_MYSQL_IT_PASSWORD";
	private static final String INTEGRATION_PROPERTY = "cloudops.mysql.integration";
	private static MySQLContainer container;

	@Override
	public void launcherSessionOpened(LauncherSession session) {
		if (!"true".equals(System.getProperty(INTEGRATION_PROPERTY)) || databaseConfigured()) {
			return;
		}
		start();
	}

	private static boolean databaseConfigured() {
		return System.getenv(ENV_URL) != null || System.getProperty(ENV_URL) != null;
	}

	/** Package-visible for the diagnostic test. */
	static synchronized void start() {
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
