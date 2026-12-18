package com.cloudopshub.audit.controller;

import java.time.LocalDateTime;
import java.util.UUID;

import com.cloudopshub.audit.entity.AuditEvent;
import com.cloudopshub.audit.service.AuditLogWriter;
import com.cloudopshub.cloudaccount.service.CloudAccountService;
import com.cloudopshub.identity.AuthTestRequests;
import com.cloudopshub.identity.mapper.PlatformUserCredentialMapper;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.tenant.service.TenantService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfSystemProperty(named = "cloudops.mysql.integration", matches = "true")
@ActiveProfiles("mysql-it")
@SpringBootTest(properties = "cloudops.sync.execution.enabled=false")
@AutoConfigureMockMvc
class AuditLogQueryIntegrationTest {
	private static final String ENDPOINT = "/api/v1/tenants/{tenantId}/audit-logs";
	private static final long JOB_ID = 9007199254740993L;
	private static final long REQUESTER_ID = 9007199254740994L;
	private static final LocalDateTime RETRY_TIME = LocalDateTime.parse("2026-12-12T02:15:04.123456");

	@Autowired private MockMvc mvc;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private PlatformTransactionManager transactionManager;
	@Autowired private PlatformUserService users;
	@Autowired private PlatformUserCredentialMapper credentials;
	@Autowired private PasswordEncoder encoder;
	@Autowired private TenantService tenants;
	@Autowired private CloudAccountService accounts;
	@Autowired private AuditLogWriter audit;
	private Fixture fixture;

	@BeforeEach
	void prepare() {
		fixture = new TransactionTemplate(transactionManager).execute(status -> {
			var adminA = createAdmin();
			var adminB = createAdmin();
			long tenantA = tenants.createTenant("audit-a-" + UUID.randomUUID(), "审计甲", adminA.id()).getId();
			long tenantB = tenants.createTenant("audit-b-" + UUID.randomUUID(), "审计乙", adminB.id()).getId();
			long emptyTenant = tenants.createTenant("audit-empty-" + UUID.randomUUID(), "审计空列表", adminA.id()).getId();
			// 本测试聚焦账号与同步事件的分页序列；创建企业审计由 TenantCreationIntegrationTest 覆盖。
			// 清除空列表企业的创建事件以保留“无事件企业返回空页”场景。
			long tenantCreatedA = auditId(tenantA, "TENANT_CREATED", tenantA);
			assertThat(jdbc.update("DELETE FROM audit_log WHERE tenant_id = ? AND action = 'TENANT_CREATED'", emptyTenant)).isOne();

			long accountA = accounts.registerMockAccount(tenantA, adminA.id(), "audit-a", "审计甲账号").getId();
			long oldestA = auditId(tenantA, "CLOUD_ACCOUNT_REGISTERED", accountA);
			accounts.registerMockAccount(tenantB, adminB.id(), "audit-b-old", "审计乙旧账号");
			audit.append(AuditEvent.syncJobRetried(tenantA, JOB_ID, adminA.id(), REQUESTER_ID, 1));
			long retryA = auditId(tenantA, "SYNC_JOB_RETRIED", JOB_ID);
			// Fix the fixture's stored UTC timestamp at microsecond precision.
			assertThat(jdbc.update("UPDATE audit_log SET occurred_at = ? WHERE tenant_id = ? AND id = ?",
					RETRY_TIME, tenantA, retryA)).isOne();
			long accountB = accounts.registerMockAccount(tenantB, adminB.id(), "audit-b-new", "审计乙新账号").getId();
			long cursorB = auditId(tenantB, "CLOUD_ACCOUNT_REGISTERED", accountB);
			audit.append(AuditEvent.syncExecutionInterrupted(tenantA, JOB_ID, REQUESTER_ID, 2));
			long newestA = auditId(tenantA, "SYNC_EXECUTION_INTERRUPTED", JOB_ID);
			return new Fixture(tenantA, tenantB, emptyTenant, adminA, adminB, accountA, oldestA, retryA, cursorB, newestA,
					tenantCreatedA);
		});
	}

	@AfterEach
	void cleanup() {
		if (fixture == null) return;
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			jdbc.update("DELETE FROM audit_log WHERE tenant_id IN (?, ?, ?)", fixture.tenantA(), fixture.tenantB(), fixture.emptyTenant());
			jdbc.update("DELETE FROM cloud_account WHERE tenant_id IN (?, ?)", fixture.tenantA(), fixture.tenantB());
			jdbc.update("DELETE FROM tenant_member WHERE tenant_id IN (?, ?, ?)", fixture.tenantA(), fixture.tenantB(), fixture.emptyTenant());
			jdbc.update("DELETE FROM tenant WHERE id IN (?, ?, ?)", fixture.tenantA(), fixture.tenantB(), fixture.emptyTenant());
			jdbc.update("DELETE FROM platform_user_credential WHERE user_id IN (?, ?)", fixture.adminA().id(), fixture.adminB().id());
			jdbc.update("DELETE FROM platform_user WHERE id IN (?, ?)", fixture.adminA().id(), fixture.adminB().id());
		});
	}

	@Test
	void pagesThroughCommittedEventsAndPreservesIdsAndUtcPrecision() throws Exception {
		var adminA = login(fixture.adminA());
		assertOnly(page(adminA, fixture.tenantA(), null), fixture.newestA(), fixture.newestA())
				.andExpect(jsonPath("$.items[0].actorType").value("SYSTEM"))
				.andExpect(jsonPath("$.items[0].actorUserId").value(nullValue()))
				.andExpect(jsonPath("$.items[0].reasonCode").value("SYNC_EXECUTION_INTERRUPTED"));
		assertOnly(page(adminA, fixture.tenantA(), fixture.newestA()), fixture.retryA(), fixture.retryA())
				.andExpect(jsonPath("$.items[0].action").value("SYNC_JOB_RETRIED"))
				.andExpect(jsonPath("$.items[0].occurredAt").value("2026-12-12T02:15:04.123456Z"))
				.andExpect(jsonPath("$.items[0].targetId").value(Long.toString(JOB_ID)))
				.andExpect(jsonPath("$.items[0].requestedByUserId").value(Long.toString(REQUESTER_ID)))
				.andExpect(jsonPath("$.items[0].actorUserId").value(Long.toString(fixture.adminA().id())))
				.andExpect(jsonPath("$.items[0].executionNumber").value(1));
		assertOnly(page(adminA, fixture.tenantA(), fixture.retryA()), fixture.oldestA(), fixture.oldestA())
				.andExpect(jsonPath("$.items[0].action").value("CLOUD_ACCOUNT_REGISTERED"))
				.andExpect(jsonPath("$.items[0].targetId").value(Long.toString(fixture.accountA())))
				.andExpect(jsonPath("$.items[0].executionNumber").value(nullValue()));
		assertOnly(page(adminA, fixture.tenantA(), fixture.oldestA()), fixture.tenantCreatedA(), null)
				.andExpect(jsonPath("$.items[0].action").value("TENANT_CREATED"))
				.andExpect(jsonPath("$.items[0].targetType").value("TENANT"))
				.andExpect(jsonPath("$.items[0].targetId").value(Long.toString(fixture.tenantA())))
				.andExpect(jsonPath("$.items[0].actorUserId").value(Long.toString(fixture.adminA().id())))
				.andExpect(jsonPath("$.items[0].requestedByUserId").value(nullValue()))
				.andExpect(jsonPath("$.items[0].executionNumber").value(nullValue()));
		page(adminA, fixture.tenantA(), fixture.tenantCreatedA())
				.andExpect(content().json("{\"items\":[],\"nextCursor\":null}", JsonCompareMode.STRICT));
		page(adminA, fixture.emptyTenant(), null)
				.andExpect(content().json("{\"items\":[],\"nextCursor\":null}", JsonCompareMode.STRICT));
	}

	@Test
	void filtersByActionOutcomeTargetTypeAndOccurredAtRange() throws Exception {
		var adminA = login(fixture.adminA());
		mvc.perform(get(ENDPOINT, fixture.tenantA()).session(adminA)
				.param("action", "SYNC_JOB_RETRIED").param("limit", "20"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].auditLogId").value(Long.toString(fixture.retryA())))
				.andExpect(jsonPath("$.items[0].action").value("SYNC_JOB_RETRIED"));
		mvc.perform(get(ENDPOINT, fixture.tenantA()).session(adminA)
				.param("outcome", "FAILED").param("limit", "20"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].action").value("SYNC_EXECUTION_INTERRUPTED"));
		mvc.perform(get(ENDPOINT, fixture.tenantA()).session(adminA)
				.param("targetType", "TENANT").param("limit", "20"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].action").value("TENANT_CREATED"));
		mvc.perform(get(ENDPOINT, fixture.tenantA()).session(adminA)
				.param("occurredFrom", "2026-12-12T02:15:04.123456Z")
				.param("occurredTo", "2026-12-12T02:15:04.123456Z").param("limit", "20"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].auditLogId").value(Long.toString(fixture.retryA())));
		mvc.perform(get(ENDPOINT, fixture.tenantA()).session(adminA)
				.param("action", "SYNC_JOB_RETRIED").param("outcome", "FAILED").param("limit", "20"))
				.andExpect(status().isOk())
				.andExpect(content().json("{\"items\":[],\"nextCursor\":null}", JsonCompareMode.STRICT));
		mvc.perform(get(ENDPOINT, fixture.tenantA()).session(adminA).param("action", "nope"))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_QUERY_PARAMETERS"));
	}

	@Test
	void scopesTheQueryEvenWhenUsingAnotherTenantsCursor() throws Exception {
		var adminA = login(fixture.adminA());
		var adminB = login(fixture.adminB());
		assertOnly(page(adminA, fixture.tenantA(), fixture.cursorB()), fixture.retryA(), fixture.retryA())
				.andExpect(jsonPath("$.items[0].tenantId").value(Long.toString(fixture.tenantA())));
		assertOnly(page(adminB, fixture.tenantB(), null), fixture.cursorB(), fixture.cursorB())
				.andExpect(jsonPath("$.items[0].tenantId").value(Long.toString(fixture.tenantB())));
		mvc.perform(get(ENDPOINT, fixture.tenantB()).session(adminA).header("X-User-Id", fixture.adminB().id()))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TENANT_ADMIN_REQUIRED"));
	}

	private ResultActions page(MockHttpSession session, long tenantId, Long cursor) throws Exception {
		var request = get(ENDPOINT, tenantId).session(session).param("limit", "1");
		if (cursor != null) request.param("beforeId", cursor.toString());
		return mvc.perform(request).andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
	}

	private static ResultActions assertOnly(ResultActions result, long id, Long cursor) throws Exception {
		return result.andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].auditLogId").value(Long.toString(id)))
				.andExpect(cursor == null ? jsonPath("$.nextCursor").value(nullValue())
						: jsonPath("$.nextCursor").value(cursor.toString()));
	}

	private long auditId(long tenant, String action, long target) {
		return jdbc.queryForObject("SELECT id FROM audit_log WHERE tenant_id = ? AND action = ? AND target_id = ?",
				Long.class, tenant, action, target);
	}

	private Admin createAdmin() {
		String username = "audit-" + UUID.randomUUID();
		String password = UUID.randomUUID().toString();
		long id = users.createUser(username).getId();
		credentials.insert(id, encoder.encode(password));
		return new Admin(id, username, password);
	}

	private MockHttpSession login(Admin admin) throws Exception {
		var csrf = AuthTestRequests.fetchCsrf(mvc, null);
		return (MockHttpSession) mvc.perform(AuthTestRequests.loginRequest(csrf, admin.username(), admin.password()))
				.andExpect(status().isOk()).andReturn().getRequest().getSession(false);
	}

	private record Admin(long id, String username, String password) {
	}

	private record Fixture(long tenantA, long tenantB, long emptyTenant, Admin adminA, Admin adminB,
			long accountA, long oldestA, long retryA, long cursorB, long newestA, long tenantCreatedA) {
	}
}
