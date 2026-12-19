package com.cloudopshub.tenant.controller;

import java.sql.SQLException;
import java.util.Locale;
import java.util.UUID;

import com.cloudopshub.audit.entity.AuditLog;
import com.cloudopshub.audit.mapper.AuditLogMapper;
import com.cloudopshub.audit.service.AuditWriteException;
import com.cloudopshub.identity.security.PlatformUserDetails;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.tenant.service.TenantService;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfSystemProperty(named = "cloudops.mysql.integration", matches = "true")
@ActiveProfiles("mysql-it")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Import(TenantCreationIntegrationTest.AuditFaultConfiguration.class)
class TenantCreationIntegrationTest {
	private final MockMvc mockMvc;
	private final PlatformUserService platformUserService;
	private final TenantService tenantService;
	private final JdbcTemplate jdbc;
	private final AuditFaultInterceptor auditFault;

	@Autowired
	TenantCreationIntegrationTest(MockMvc mockMvc, PlatformUserService platformUserService, TenantService tenantService,
			JdbcTemplate jdbc, AuditFaultInterceptor auditFault) {
		this.mockMvc = mockMvc;
		this.platformUserService = platformUserService;
		this.tenantService = tenantService;
		this.jdbc = jdbc;
		this.auditFault = auditFault;
	}

	@Test
	void commitsTheTenantAndItsFirstAdminAndRejectsARepeatedCode() throws Exception {
		String code = "tenant-" + UUID.randomUUID();
		String username = "creator-" + UUID.randomUUID();
		long creatorId = platformUserService.createUser(username).getId();
		var creator = new PlatformUserDetails(creatorId, username, "test-only");
		try {
			mockMvc.perform(createRequest(creator, " " + code.toUpperCase(Locale.ROOT) + " "))
					.andExpect(status().isCreated())
					.andExpect(jsonPath("$.tenantId").isString())
					.andExpect(jsonPath("$.code").value(code))
					.andExpect(jsonPath("$.displayName").value("测试公司"));

			long tenantId = jdbc.queryForObject("SELECT id FROM tenant WHERE code = ?", Long.class, code);
			assertThat(jdbc.queryForObject("SELECT display_name FROM tenant WHERE id = ?", String.class, tenantId))
					.isEqualTo("测试公司");
			assertThat(jdbc.queryForObject("SELECT role FROM tenant_member WHERE tenant_id = ? AND user_id = ?",
					String.class, tenantId, creatorId)).isEqualTo("ADMIN");
			assertThat(jdbc.queryForMap("""
					SELECT target_type, actor_type, actor_user_id, requested_by_user_id, outcome, reason_code, execution_number
					FROM audit_log WHERE tenant_id = ? AND action = 'TENANT_CREATED' AND target_id = ?
					""", tenantId, tenantId))
					.containsEntry("target_type", "TENANT").containsEntry("actor_type", "USER")
					.containsEntry("actor_user_id", creatorId).containsEntry("requested_by_user_id", null)
					.containsEntry("outcome", "SUCCEEDED").containsEntry("reason_code", null)
					.containsEntry("execution_number", 0);

			mockMvc.perform(createRequest(creator, code))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("TENANT_CODE_CONFLICT"));
			assertThat(countTenants(code)).isEqualTo(1);
			assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM tenant_member WHERE tenant_id = ?", Long.class, tenantId))
					.isEqualTo(1);
		} finally {
			jdbc.update("DELETE FROM audit_log WHERE tenant_id IN (SELECT id FROM tenant WHERE code = ?)", code);
			jdbc.update("DELETE FROM tenant_member WHERE user_id = ? AND tenant_id IN (SELECT id FROM tenant WHERE code = ?)",
					creatorId, code);
			jdbc.update("DELETE FROM tenant WHERE code = ?", code);
			jdbc.update("DELETE FROM platform_user WHERE id = ?", creatorId);
		}
	}

	@Test
	void rollsBackTheTenantWhenInsertingTheAdminFails() {
		String code = "rollback-" + UUID.randomUUID();
		long missingCreatorId = Long.MAX_VALUE;
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM platform_user WHERE id = ?", Long.class, missingCreatorId))
				.isZero();
		assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
		try {
			// No test transaction wraps the Spring service transaction or the verification query.
			var failure = catchThrowableOfType(DataIntegrityViolationException.class,
					() -> tenantService.createTenant(code, "回滚测试公司", missingCreatorId));
			assertThat(failure).isNotNull().hasMessageContaining("tenant_member");
			assertThat(failure.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class, cause -> {
				assertThat(cause.getSQLState()).isEqualTo("23000");
				assertThat(cause.getErrorCode()).isIn(1216, 1452);
			});
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
			assertThat(countTenants(code)).isZero();
		} finally {
			jdbc.update("DELETE FROM tenant WHERE code = ?", code);
		}
	}

	@Test
	void auditWriteFailureRollsBackTheTenantAndItsFirstAdmin() {
		String code = "audit-rollback-" + UUID.randomUUID();
		String username = "audit-creator-" + UUID.randomUUID();
		long creatorId = platformUserService.createUser(username).getId();
		auditFault.enable();
		try {
			assertThatThrownBy(() -> tenantService.createTenant(code, "审计失败回滚公司", creatorId))
					.isInstanceOf(AuditWriteException.class);
		} finally {
			auditFault.disable();
		}
		try {
			assertThat(countTenants(code)).isZero();
			assertThat(jdbc.queryForObject(
					"SELECT COUNT(*) FROM tenant_member WHERE user_id = ?", Long.class, creatorId)).isZero();
			assertThat(jdbc.queryForObject("""
					SELECT COUNT(*) FROM audit_log WHERE action = 'TENANT_CREATED' AND actor_user_id = ?
					""", Long.class, creatorId)).isZero();
		} finally {
			jdbc.update("DELETE FROM platform_user WHERE id = ?", creatorId);
		}
	}

	private long countTenants(String code) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM tenant WHERE code = ?", Long.class, code);
	}

	private static MockHttpServletRequestBuilder createRequest(PlatformUserDetails creator, String code) {
		return post("/api/v1/tenants").with(user(creator)).with(csrf().asHeader()).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"code":"%s","displayName":" 测试公司 "}
						""".formatted(code));
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class AuditFaultConfiguration {
		@Bean
		AuditFaultInterceptor auditFaultInterceptor() {
			return new AuditFaultInterceptor();
		}
	}

	/**
	 * Forces the audit_log insert to fail by rewriting the target id to a non-positive value,
	 * reusing the same trick as SyncJobIntegrationTest.InsertBarrier.
	 */
	@Intercepts(@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}))
	static class AuditFaultInterceptor implements Interceptor {
		private volatile boolean failing;

		void enable() {
			failing = true;
		}

		void disable() {
			failing = false;
		}

		@Override
		public Object intercept(Invocation invocation) throws Throwable {
			var statement = (MappedStatement) invocation.getArgs()[0];
			if (failing && statement.getId().equals(AuditLogMapper.class.getName() + ".insert")
					&& invocation.getArgs()[1] instanceof AuditLog row) {
				invocation.getArgs()[1] = new AuditLog(row.tenantId(), row.actorType(), row.actorUserId(), row.action(),
						row.targetType(), -1, row.outcome(), row.reasonCode(), row.requestedByUserId(), row.executionNumber());
				return invocation.proceed();
			}
			return invocation.proceed();
		}
	}
}
