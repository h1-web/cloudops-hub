package com.cloudopshub.sync.controller;

import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.cloudopshub.cloudaccount.service.CloudAccountService;
import com.cloudopshub.identity.AuthTestRequests;
import com.cloudopshub.identity.AuthTestRequests.CsrfSession;
import com.cloudopshub.identity.mapper.PlatformUserCredentialMapper;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.inventory.mapper.CloudResourceMapper;
import com.cloudopshub.sync.mapper.SyncJobMapper;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.service.TenantMemberService;
import com.cloudopshub.tenant.service.TenantService;
import com.jayway.jsonpath.JsonPath;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfSystemProperty(named = "cloudops.mysql.integration", matches = "true")
@ActiveProfiles("mysql-it")
@SpringBootTest
@AutoConfigureMockMvc
class SyncJobIntegrationTest {
	private static final String ENDPOINT = "/api/v1/tenants/{tenantId}/cloud-accounts/{cloudAccountId}/sync-jobs";
	private static final String RESOURCES = "/api/v1/tenants/{tenantId}/resources";
	private static final String NOT_FOUND = """
			{"code":"CLOUD_ACCOUNT_NOT_FOUND","message":"云账号不存在"}
			""";
	@Autowired private MockMvc mvc;
	@Autowired private PlatformUserService users;
	@Autowired private PlatformUserCredentialMapper credentials;
	@Autowired private PasswordEncoder encoder;
	@Autowired private TenantService tenants;
	@Autowired private TenantMemberService members;
	@Autowired private CloudAccountService accounts;
	@Autowired private CloudResourceMapper resources;
	@Autowired private SyncJobMapper jobs;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private PlatformTransactionManager transactionManager;
	@Autowired private InsertBarrier insertBarrier;
	private Fixture fixture;

	@BeforeEach
	void prepare() {
		fixture = new TransactionTemplate(transactionManager).execute(status -> {
			var admin = createUser();
			var member = createUser();
			var outsider = createUser();
			long tenantA = tenants.createTenant("sync-a-" + UUID.randomUUID(), "甲公司", admin.id()).getId();
			long tenantB = tenants.createTenant("sync-b-" + UUID.randomUUID(), "乙公司", outsider.id()).getId();
			members.addMember(tenantA, member.id(), TenantRole.MEMBER);
			long accountA = accounts.registerMockAccount(tenantA, admin.id(), "mock-acct-a", "甲账号").getId();
			long accountB = accounts.registerMockAccount(tenantB, outsider.id(), "mock-acct-b", "乙账号").getId();
			resources.upsertObservation(tenantA, accountA, "VM_INSTANCE", "mock-cn-north", "vm-existing",
					"已有资源", "RUNNING", LocalDateTime.parse("2026-12-11T00:00:00"));
			return new Fixture(tenantA, tenantB, accountA, accountB, admin, member, outsider);
		});
	}

	@AfterEach
	void cleanUp() {
		if (fixture == null) return;
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			jdbc.update("DELETE FROM sync_job WHERE tenant_id IN (?, ?)", fixture.tenantA(), fixture.tenantB());
			jdbc.update("DELETE FROM cloud_resource WHERE tenant_id IN (?, ?)", fixture.tenantA(), fixture.tenantB());
			jdbc.update("DELETE FROM cloud_account WHERE tenant_id IN (?, ?)", fixture.tenantA(), fixture.tenantB());
			jdbc.update("DELETE FROM tenant_member WHERE tenant_id IN (?, ?)", fixture.tenantA(), fixture.tenantB());
			jdbc.update("DELETE FROM platform_user_credential WHERE user_id IN (?, ?, ?)",
					fixture.admin().id(), fixture.member().id(), fixture.outsider().id());
			jdbc.update("DELETE FROM platform_user WHERE id IN (?, ?, ?)",
					fixture.admin().id(), fixture.member().id(), fixture.outsider().id());
			jdbc.update("DELETE FROM tenant WHERE id IN (?, ?)", fixture.tenantA(), fixture.tenantB());
		});
	}

	@Test
	void createsPendingAndReplaysWithResourcesUnchanged() throws Exception {
		CsrfSession session = login(fixture.admin());
		String before = resourcePage(session);
		var resourceRowsBefore = resourceRows();
		assertThat(resourceRowsBefore).hasSize(1);
		Instant earliest = Instant.now().minusSeconds(1);
		String created = mvc.perform(submit(session, fixture.tenantA(), fixture.accountA(), "same-request"))
				.andExpect(status().isCreated()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.tenantId").value(Long.toString(fixture.tenantA())))
				.andExpect(jsonPath("$.cloudAccountId").value(Long.toString(fixture.accountA())))
				.andExpect(jsonPath("$.requestedByUserId").value(Long.toString(fixture.admin().id())))
				.andExpect(jsonPath("$.status").value("PENDING")).andReturn().getResponse().getContentAsString();
		mvc.perform(submit(session, fixture.tenantA(), fixture.accountA(), "same-request"))
				.andExpect(status().isOk()).andExpect(content().json(created, JsonCompareMode.STRICT));
		String responseId = JsonPath.read(created, "$.syncJobId");
		String responseTime = JsonPath.read(created, "$.createdAt");
		assertThat(Instant.parse(responseTime)).isBetween(earliest, Instant.now());
		var stored = jobs.selectByRequestForShare(fixture.tenantA(), fixture.accountA(), fixture.admin().id(), "same-request");
		assertThat(Long.toString(stored.id())).isEqualTo(responseId);
		assertThat(stored.createdAt().toInstant(ZoneOffset.UTC).toString()).isEqualTo(responseTime);
		assertThat(countJobs()).isOne();
		assertThat(resourceRows()).isEqualTo(resourceRowsBefore);
		assertThat(resourcePage(session)).isEqualTo(before);
	}

	@Test
	void rejectsUnauthorizedAndOutOfScopeRequestsWithoutWrites() throws Exception {
		CsrfSession admin = login(fixture.admin());
		CsrfSession member = login(fixture.member());
		CsrfSession outsider = login(fixture.outsider());
		CsrfSession anonymous = AuthTestRequests.fetchCsrf(mvc, null);
		long a = fixture.tenantA();
		long account = fixture.accountA();
		assertThat(countJobs()).isZero();
		assertError(mvc.perform(submit(anonymous, a, account, "denied")), 401, "AUTHENTICATION_REQUIRED");
		assertError(mvc.perform(post(ENDPOINT, a, account).session(admin.session()).header("Idempotency-Key", "denied")),
				403, "CSRF_INVALID");
		assertError(mvc.perform(submit(member, a, account, "denied")), 403, "TENANT_ADMIN_REQUIRED");
		assertError(mvc.perform(submit(outsider, a, account, "denied")), 403, "TENANT_ADMIN_REQUIRED");
		mvc.perform(submit(admin, a, fixture.accountB(), "denied"))
				.andExpect(status().isNotFound()).andExpect(content().json(NOT_FOUND, JsonCompareMode.STRICT));
		mvc.perform(submit(admin, a, Long.MAX_VALUE, "denied"))
				.andExpect(status().isNotFound()).andExpect(content().json(NOT_FOUND, JsonCompareMode.STRICT));
		assertThat(countJobs()).isZero();
	}

	@Test
	void compositeForeignKeyRejectsARealAccountFromAnotherTenant() {
		var failure = catchThrowableOfType(DataIntegrityViolationException.class,
				() -> jobs.insertPending(fixture.tenantA(), fixture.accountB(), fixture.admin().id(), "wrong-owner"));
		assertThat(failure).isNotNull();
		assertThat(failure.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class, sql -> {
			assertThat(sql.getSQLState()).isEqualTo("23000");
			assertThat(sql.getErrorCode()).isIn(1216, 1452);
		});
		assertThat(countJobs()).isZero();
	}

	@Test
	void concurrentSubmissionsAfterBothAuthorizationsReturnOnePendingRow() throws Exception {
		CsrfSession first = login(fixture.admin());
		CsrfSession second = login(fixture.admin());
		long a = fixture.tenantA();
		long account = fixture.accountA();
		String key = UUID.randomUUID().toString();
		insertBarrier.enable(key);
		var executor = Executors.newFixedThreadPool(2);
		try {
			var one = executor.submit(() -> mvc.perform(submit(first, a, account, key)).andReturn().getResponse());
			var two = executor.submit(() -> mvc.perform(submit(second, a, account, key)).andReturn().getResponse());
			var responseOne = one.get(25, TimeUnit.SECONDS);
			var responseTwo = two.get(25, TimeUnit.SECONDS);
			assertThat(new int[]{responseOne.getStatus(), responseTwo.getStatus()}).containsExactlyInAnyOrder(201, 200);
			assertThat(responseOne.getContentAsString()).isEqualTo(responseTwo.getContentAsString());
			String id = JsonPath.read(responseOne.getContentAsString(), "$.syncJobId");
			var stored = jobs.selectByRequestForShare(a, account, fixture.admin().id(), key);
			assertThat(Long.toString(stored.id())).isEqualTo(id);
			assertThat(stored.status()).isEqualTo("PENDING");
			assertThat(countJobs()).isOne();
		} finally {
			executor.shutdownNow();
			try {
				assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
			} finally {
				insertBarrier.disable();
			}
		}
	}

	@Test
	void sameKeyCanBeUsedByADifferentCallerOrForADifferentAccount() throws Exception {
		members.addMember(fixture.tenantA(), fixture.outsider().id(), TenantRole.ADMIN);
		long another = accounts.registerMockAccount(fixture.tenantA(), fixture.admin().id(), "mock-aux", "甲备用").getId();
		var admin = login(fixture.admin());
		var other = login(fixture.outsider());
		mvc.perform(submit(admin, fixture.tenantA(), fixture.accountA(), "shared")).andExpect(status().isCreated());
		mvc.perform(submit(other, fixture.tenantA(), fixture.accountA(), "shared")).andExpect(status().isCreated());
		mvc.perform(submit(admin, fixture.tenantA(), another, "shared")).andExpect(status().isCreated());
		mvc.perform(submit(other, fixture.tenantB(), fixture.accountB(), "shared")).andExpect(status().isCreated());
		assertThat(countJobs()).isEqualTo(4);
	}

	private CsrfSession login(TestUser user) throws Exception {
		var csrf = AuthTestRequests.fetchCsrf(mvc, null);
		var session = (MockHttpSession) mvc.perform(AuthTestRequests.loginRequest(csrf, user.username(), user.password()))
				.andExpect(status().isOk()).andReturn().getRequest().getSession(false);
		return AuthTestRequests.fetchCsrf(mvc, session);
	}

	private TestUser createUser() {
		String username = "sync-" + UUID.randomUUID();
		String password = UUID.randomUUID().toString();
		long id = users.createUser(username).getId();
		credentials.insert(id, encoder.encode(password));
		return new TestUser(id, username, password);
	}

	private long countJobs() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM sync_job WHERE tenant_id IN (?, ?)",
				Long.class, fixture.tenantA(), fixture.tenantB());
	}

	private java.util.List<Map<String, Object>> resourceRows() {
		return jdbc.queryForList("SELECT * FROM cloud_resource WHERE tenant_id IN (?, ?) ORDER BY id",
				fixture.tenantA(), fixture.tenantB());
	}

	private String resourcePage(CsrfSession session) throws Exception {
		return mvc.perform(get(RESOURCES, fixture.tenantA()).session(session.session())).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
	}

	private static MockHttpServletRequestBuilder submit(CsrfSession session, long tenant, long account, String key) {
		return post(ENDPOINT, tenant, account).session(session.session()).header(session.headerName(), session.token())
				.header("Idempotency-Key", key);
	}

	private static void assertError(ResultActions result, int httpStatus, String code) throws Exception {
		result.andExpect(status().is(httpStatus)).andExpect(jsonPath("$.code").value(code));
	}

	private record TestUser(long id, String username, String password) {
	}

	private record Fixture(long tenantA, long tenantB, long accountA, long accountB,
			TestUser admin, TestUser member, TestUser outsider) {
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class ConcurrencyConfiguration {
		@Bean
		InsertBarrier syncJobInsertBarrier() {
			return new InsertBarrier();
		}
	}

	@Intercepts(@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}))
	static class InsertBarrier implements Interceptor {
		private volatile Gate gate;

		void enable(String key) {
			gate = new Gate(key, new CyclicBarrier(2));
		}

		void disable() {
			gate = null;
		}

		@Override
		public Object intercept(Invocation invocation) throws Throwable {
			Gate active = gate;
			if (active != null && ((MappedStatement) invocation.getArgs()[0]).getId().equals(SyncJobMapper.class.getName() + ".insertPending")
					&& active.key().equals(((Map<?, ?>) invocation.getArgs()[1]).get("key"))) {
				assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
				active.barrier().await(10, TimeUnit.SECONDS);
			}
			return invocation.proceed();
		}

		private record Gate(String key, CyclicBarrier barrier) {
		}
	}
}
