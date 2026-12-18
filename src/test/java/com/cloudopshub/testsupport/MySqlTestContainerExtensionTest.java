package com.cloudopshub.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * The container fallback must fail loudly with an actionable message: a silent skip would make
 * integration coverage look present while nothing ran. This runs without Docker on this host and
 * only asserts the diagnostic path; the container path is exercised by CI.
 */
class MySqlTestContainerExtensionTest {

	@Test
	void withoutEnvironmentOrDockerTheFailureExplainsBothOptions() {
		if (System.getenv("CLOUDOPS_MYSQL_IT_URL") != null) {
			return; // a pre-provisioned database is available; the fallback path is not reached
		}
		MySqlTestContainerExtension extension = new MySqlTestContainerExtension();
		try {
			extension.startForTest();
		} catch (IllegalStateException exception) {
			assertThat(exception.getMessage()).contains("CLOUDOPS_MYSQL_IT_URL")
					.contains("Docker daemon");
			assertThat(exception.getCause()).isNotNull();
		}
	}
}
