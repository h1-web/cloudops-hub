package com.cloudopshub.sync.controller;

import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.cloudopshub.audit.entity.AuditEvent;
import com.cloudopshub.audit.entity.AuditEvent.Action;
import com.cloudopshub.audit.entity.AuditLog;
import com.cloudopshub.audit.mapper.AuditLogMapper;
import com.cloudopshub.audit.service.AuditLogWriter;
import com.cloudopshub.audit.service.AuditWriteException;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException.Reason;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.AccountReference;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.Status;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.VmInstanceSnapshot;
import com.cloudopshub.cloudaccount.adapter.MockCloudInstanceReader;
import com.cloudopshub.cloudaccount.service.CloudAccountService;
import com.cloudopshub.identity.AuthTestRequests;
import com.cloudopshub.identity.AuthTestRequests.CsrfSession;
import com.cloudopshub.identity.mapper.PlatformUserCredentialMapper;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.inventory.mapper.CloudResourceMapper;
import com.cloudopshub.sync.mapper.SyncJobMapper;
import com.cloudopshub.sync.service.SyncJobRunner;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfSystemProperty(named = "cloudops.mysql.integration", matches = "true")
@ActiveProfiles("mysql-it")
@SpringBootTest(properties = "cloudops.sync.execution.enabled=false")
@AutoConfigureMockMvc
class SyncJobIntegrationTest {
	private static final String ENDPOINT = "/api/v1/tenants/{tenantId}/cloud-accounts/{cloudAccountId}/sync-jobs";
	private static final String RESOURCES = "/api/v1/tenants/{tenantId}/resources";
	private static final String RETRY = "/api/v1/tenants/{tenantId}/sync-jobs/{syncJobId}/retry";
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
	@Autowired private SyncJobRunner runner;
	@Autowired private AuditLogWriter audit;
	@MockitoSpyBean private MockCloudInstanceReader reader;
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
			jdbc.update("DELETE FROM audit_log WHERE tenant_id IN (?, ?)", fixture.tenantA(), fixture.tenantB());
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
		assertThat(auditEvents(fixture.tenantA(), stored.id())).singleElement().satisfies(row -> assertThat(row)
				.containsEntry("action", "SYNC_JOB_CREATED").containsEntry("actor_type", "USER")
				.containsEntry("actor_user_id", fixture.admin().id()).containsEntry("requested_by_user_id", fixture.admin().id())
				.containsEntry("execution_number", 0).containsEntry("outcome", "SUCCEEDED"));
		assertThat(auditEvents(fixture.tenantB(), stored.id())).isEmpty();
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
		assertThat(jdbc.queryForObject("""
				SELECT COUNT(*) FROM audit_log WHERE tenant_id IN (?, ?) AND target_type = 'SYNC_JOB'
				""", Long.class, fixture.tenantA(), fixture.tenantB())).isZero();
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
			assertThat(auditEvents(a, stored.id())).extracting(row -> row.get("action"))
					.containsExactly("SYNC_JOB_CREATED");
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

	@Test
	void competingWorkersReadOnlyOnceAfterTheClaimCommits() throws Exception {
		long id = pending(fixture.accountA(), "competing");
		var entered = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var account = new AccountReference("MOCK", "mock-acct-a");
		doAnswer(invocation -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
			assertThat(jobResult(id)).containsEntry("status", "RUNNING");
			entered.countDown();
			assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
			return invocation.callRealMethod();
		}).when(reader).readVmInstances(account);
		var executor = Executors.newFixedThreadPool(2);
		try {
			var first = executor.submit(() -> runner.run(fixture.tenantA(), id));
			assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
			var second = executor.submit(() -> runner.run(fixture.tenantA(), id));
			second.get(10, TimeUnit.SECONDS);
			release.countDown();
			first.get(10, TimeUnit.SECONDS);
		} finally {
			release.countDown();
			executor.shutdownNow();
			assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
		}
		org.mockito.Mockito.verify(reader).readVmInstances(account);
		assertThat(jobResult(id)).containsEntry("status", "SUCCEEDED").containsEntry("resource_count", 2L);
		assertThat(resourceRows()).hasSize(3);
	}

	@Test
	void repeatedExecutionPreservesResourceIdsAndEmptyReadsPreserveRows() {
		long tenant = fixture.tenantA();
		runner.run(tenant, pending(fixture.accountA(), "first"));
		var ids = resourceRows().stream().map(row -> row.get("id")).toList();
		assertThat(ids).hasSize(3);
		runner.run(tenant, pending(fixture.accountA(), "second"));
		assertThat(resourceRows().stream().map(row -> row.get("id"))).containsExactlyElementsOf(ids);
		var beforeEmpty = resourceRows();
		doReturn(List.of()).when(reader).readVmInstances(new AccountReference("MOCK", "mock-acct-a"));
		long empty = pending(fixture.accountA(), "empty");
		runner.run(tenant, empty);
		assertThat(jobResult(empty)).containsEntry("status", "SUCCEEDED").containsEntry("resource_count", 0L);
		assertThat(resourceRows()).isEqualTo(beforeEmpty);
	}

	@Test
	void failedReadAndMissingAdministratorHaveSafeTerminalCodesAndNoWrites() {
		long tenant = fixture.tenantA();
		long failingAccount = accounts.registerMockAccount(tenant, fixture.admin().id(), "mock-acct-fail", "读取失败").getId();
		long failed = pending(failingAccount, "failed-read");
		long revoked = pending(fixture.accountA(), "revoked");
		var before = resourceRows();
		runner.run(tenant, failed);
		assertThat(jobResult(failed)).containsEntry("status", "FAILED").containsEntry("failure_code", "CLOUD_READ_FAILED")
				.containsEntry("resource_count", null);
		org.mockito.Mockito.clearInvocations(reader);
		jdbc.update("UPDATE tenant_member SET role = 'MEMBER' WHERE tenant_id = ? AND user_id = ?", tenant, fixture.admin().id());
		runner.run(tenant, revoked);
		assertThat(jobResult(revoked)).containsEntry("status", "FAILED").containsEntry("failure_code", "REQUESTER_NOT_ADMIN");
		verifyNoInteractions(reader);
		assertThat(resourceRows()).isEqualTo(before);
	}

	@Test
	void actualSuccessUpdateFailureRollsBackResourcesBeforeRecordingFailure() {
		long id = pending(fixture.accountA(), "rollback");
		var before = resourceRows();
		insertBarrier.failSuccessFor = id;
		try {
			runner.run(fixture.tenantA(), id);
			assertThat(insertBarrier.rejectedSuccess).isTrue();
		} finally {
			insertBarrier.failSuccessFor = 0;
			insertBarrier.rejectedSuccess = false;
		}
		assertThat(resourceRows()).isEqualTo(before);
		assertThat(jobResult(id)).containsEntry("status", "FAILED").containsEntry("failure_code", "SYNC_EXECUTION_FAILED")
				.containsEntry("resource_count", 2L);
	}

	@Test
	void listsRecentResultsForMembersAndReplaysTheCurrentState() throws Exception {
		var admin = login(fixture.admin());
		var member = login(fixture.member());
		var outsider = login(fixture.outsider());
		long tenant = fixture.tenantA();
		long first = pending(fixture.accountA(), "executed");
		runner.run(fixture.tenantB(), first);
		assertThat(jobResult(first)).containsEntry("status", "PENDING");
		runner.run(tenant, first);
		long second = pending(fixture.accountA(), "waiting");
		var endpoint = "/api/v1/tenants/{tenantId}/sync-jobs";
		mvc.perform(get(endpoint, tenant).session(member.session()))
				.andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.items.length()").value(2))
				.andExpect(jsonPath("$.items[0].syncJobId").value(Long.toString(second)))
				.andExpect(jsonPath("$.items[1].syncJobId").value(Long.toString(first)))
				.andExpect(jsonPath("$.items[1].cloudAccountId").value(Long.toString(fixture.accountA())))
				.andExpect(jsonPath("$.items[1].status").value("SUCCEEDED"))
				.andExpect(jsonPath("$.items[1].startedAt").exists()).andExpect(jsonPath("$.items[1].finishedAt").exists())
				.andExpect(jsonPath("$.items[1].resourceCount").value(2))
				.andExpect(jsonPath("$.items[1].idempotencyKey").doesNotHaveJsonPath());
		mvc.perform(get(endpoint, tenant).session(admin.session()).param("limit", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
		assertError(mvc.perform(get(endpoint, tenant).session(admin.session()).param("limit", "101")), 400, "INVALID_QUERY_PARAMETERS");
		assertError(mvc.perform(get(endpoint, tenant).session(outsider.session())), 403, "TENANT_MEMBERSHIP_REQUIRED");
		assertError(mvc.perform(get(endpoint, tenant)), 401, "AUTHENTICATION_REQUIRED");
		mvc.perform(get(endpoint, fixture.tenantB()).session(outsider.session()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
		mvc.perform(submit(admin, tenant, fixture.accountA(), "executed")).andExpect(status().isOk())
				.andExpect(jsonPath("$.syncJobId").value(Long.toString(first)))
				.andExpect(jsonPath("$.status").value("SUCCEEDED"));
	}

	@Test
	void failedReadCanBeRetriedSuccessfullyOnTheSameJob() throws Exception {
		var calls = new AtomicInteger();
		doAnswer(invocation -> {
			if (calls.incrementAndGet() == 1) throw new CloudInstanceReadException(Reason.MOCK_FAILURE, "first test read");
			return invocation.callRealMethod();
		}).when(reader).readVmInstances(new AccountReference("MOCK", "mock-acct-a"));
		long tenant = fixture.tenantA();
		long id = pending(fixture.accountA(), "retry-original-key");
		var admin = login(fixture.admin());
		members.addMember(tenant, fixture.outsider().id(), TenantRole.ADMIN);
		var retryAdmin = login(fixture.outsider());
		var before = jobResult(id);
		runner.run(tenant, id);
		assertThat(jobResult(id)).containsEntry("status", "FAILED").containsEntry("execution_number", 1)
				.containsEntry("failure_code", "CLOUD_READ_FAILED");
		assertThat(resourceRows()).hasSize(1);
		assertThat(auditEvents(tenant, id)).singleElement().satisfies(row -> assertThat(row)
				.containsEntry("action", "SYNC_EXECUTION_FAILED").containsEntry("actor_type", "SYSTEM")
				.containsEntry("actor_user_id", null).containsEntry("reason_code", "CLOUD_READ_FAILED")
				.containsEntry("execution_number", 1).containsEntry("outcome", "FAILED"));
		mvc.perform(retry(retryAdmin, tenant, id, 1)).andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.syncJobId").value(Long.toString(id)))
				.andExpect(jsonPath("$.executionNumber").value(1)).andExpect(jsonPath("$.status").value("PENDING"));
		assertThat(jobResult(id)).containsEntry("status", "PENDING").containsEntry("execution_number", 1)
				.containsEntry("created_at", before.get("created_at")).containsEntry("idempotency_key", before.get("idempotency_key"))
				.containsEntry("started_at", null).containsEntry("finished_at", null).containsEntry("failure_code", null);
		runner.run(tenant, id);
		assertThat(jobResult(id)).containsEntry("status", "SUCCEEDED").containsEntry("execution_number", 2)
				.containsEntry("resource_count", 2L).containsEntry("execution_expires_at", null);
		assertThat(calls.get()).isEqualTo(2);
		assertThat(resourceRows()).hasSize(3);
		var events = auditEvents(tenant, id);
		assertThat(events).extracting(row -> row.get("action"))
				.containsExactly("SYNC_EXECUTION_FAILED", "SYNC_JOB_RETRIED", "SYNC_EXECUTION_SUCCEEDED");
		assertThat(events.get(1)).containsEntry("actor_user_id", fixture.outsider().id())
				.containsEntry("requested_by_user_id", fixture.admin().id()).containsEntry("execution_number", 1);
		assertThat(events.get(2)).containsEntry("actor_user_id", null).containsEntry("actor_type", "SYSTEM")
				.containsEntry("execution_number", 2).containsEntry("outcome", "SUCCEEDED");
		mvc.perform(submit(admin, tenant, fixture.accountA(), "retry-original-key")).andExpect(status().isOk())
				.andExpect(jsonPath("$.syncJobId").value(Long.toString(id))).andExpect(jsonPath("$.status").value("SUCCEEDED"));
		assertThat(countJobs()).isOne();
	}

	@Test
	void concurrentRetryQueuesOnceAndStaleOrUnauthorizedRetryLeavesRowsUnchanged() throws Exception {
		long tenant = fixture.tenantA();
		long account = accounts.registerMockAccount(tenant, fixture.admin().id(), "mock-acct-fail", "失败账号").getId();
		long id = pending(account, "retry-concurrent");
		runner.run(tenant, id);
		var admin = login(fixture.admin());
		var otherSession = login(fixture.admin());
		var member = login(fixture.member());
		var outsider = login(fixture.outsider());
		var failed = jobResult(id);
		assertError(mvc.perform(retry(member, tenant, id, 1)), 403, "TENANT_ADMIN_REQUIRED");
		assertError(mvc.perform(retry(outsider, tenant, id, 1)), 403, "TENANT_ADMIN_REQUIRED");
		assertError(mvc.perform(retry(outsider, fixture.tenantB(), id, 1)), 404, "SYNC_JOB_NOT_FOUND");
		assertThat(jobResult(id)).isEqualTo(failed);
		insertBarrier.enableRetry(id);
		var pool = Executors.newFixedThreadPool(2);
		try {
			var a = pool.submit(() -> mvc.perform(retry(admin, tenant, id, 1)).andReturn().getResponse().getStatus());
			var b = pool.submit(() -> mvc.perform(retry(otherSession, tenant, id, 1)).andReturn().getResponse().getStatus());
			assertThat(new int[]{a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS)})
					.containsExactlyInAnyOrder(200, 409);
		} finally {
			pool.shutdownNow();
			insertBarrier.disableRetry();
			assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
		}
		assertThat(jobResult(id)).containsEntry("status", "PENDING").containsEntry("execution_number", 1);
		runner.run(tenant, id);
		var failedAgain = jobResult(id);
		assertError(mvc.perform(retry(admin, tenant, id, 1)), 409, "SYNC_JOB_NOT_RETRYABLE");
		assertThat(jobResult(id)).isEqualTo(failedAgain);
		mvc.perform(retry(admin, tenant, id, 2)).andExpect(status().isOk());
		runner.run(tenant, id);
		var exhausted = jobResult(id);
		assertThat(exhausted).containsEntry("status", "FAILED").containsEntry("execution_number", 3);
		assertError(mvc.perform(retry(admin, tenant, id, 3)), 409, "SYNC_JOB_NOT_RETRYABLE");
		assertThat(jobResult(id)).isEqualTo(exhausted);
		assertThat(countJobs()).isOne();
		assertThat(auditEvents(tenant, id)).filteredOn(row -> row.get("action").equals("SYNC_JOB_RETRIED"))
				.extracting(row -> row.get("execution_number")).containsExactly(1, 2);
		assertThat(auditEvents(fixture.tenantB(), id)).isEmpty();
	}

	@Test
	void permissionsFailureCannotBeRequeuedEvenAfterPermissionsAreRestored() throws Exception {
		long tenant = fixture.tenantA();
		long id = pending(fixture.accountA(), "retry-permissions");
		jdbc.update("UPDATE tenant_member SET role = 'MEMBER' WHERE tenant_id = ? AND user_id = ?", tenant, fixture.admin().id());
		runner.run(tenant, id);
		jdbc.update("UPDATE tenant_member SET role = 'ADMIN' WHERE tenant_id = ? AND user_id = ?", tenant, fixture.admin().id());
		var failed = jobResult(id);
		assertThat(failed).containsEntry("failure_code", "REQUESTER_NOT_ADMIN");
		assertError(mvc.perform(retry(login(fixture.admin()), tenant, id, 1)), 409, "SYNC_JOB_NOT_RETRYABLE");
		assertThat(jobResult(id)).isEqualTo(failed);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void expiredExecutionCannotFinishEvenBeforeTheRecoveryScan(boolean readFails) {
		long tenant = fixture.tenantA();
		long id = pending(fixture.accountA(), "expired-before-scan");
		doAnswer(invocation -> {
			elapseLease(tenant, id);
			if (readFails) throw new CloudInstanceReadException(Reason.MOCK_FAILURE, "expired test read");
			return invocation.callRealMethod();
		}).when(reader).readVmInstances(new AccountReference("MOCK", "mock-acct-a"));
		var before = resourceRows();
		runner.run(tenant, id);
		assertThat(jobResult(id)).containsEntry("status", "RUNNING").containsEntry("execution_number", 1)
				.containsEntry("resource_count", null).containsEntry("failure_code", null);
		assertThat(resourceRows()).isEqualTo(before);
		assertThat(auditEvents(tenant, id)).isEmpty();
		runner.recoverExpired();
		assertThat(jobResult(id)).containsEntry("status", "FAILED").containsEntry("failure_code", "SYNC_EXECUTION_INTERRUPTED");
		runner.recoverExpired();
		assertThat(auditEvents(tenant, id)).extracting(row -> row.get("action"))
				.containsExactly("SYNC_EXECUTION_INTERRUPTED");
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void expiredWorkerCannotWriteResourcesOrFailTheNewExecution(boolean oldReadFails) throws Exception {
		long tenant = fixture.tenantA();
		long id = pending(fixture.accountA(), "retry-expired");
		var oldEntered = new CountDownLatch(1);
		var oldRelease = new CountDownLatch(1);
		var newEntered = new CountDownLatch(1);
		var newRelease = new CountDownLatch(1);
		var calls = new AtomicInteger();
		doAnswer(invocation -> {
			if (calls.incrementAndGet() == 1) {
				oldEntered.countDown();
				assertThat(oldRelease.await(12, TimeUnit.SECONDS)).isTrue();
				if (oldReadFails) throw new CloudInstanceReadException(Reason.MOCK_FAILURE, "late test read");
				return List.of(new VmInstanceSnapshot("vm-stale-execution", "Old result", "mock-cn-north", Status.RUNNING, Instant.now()));
			}
			newEntered.countDown();
			assertThat(newRelease.await(12, TimeUnit.SECONDS)).isTrue();
			return invocation.callRealMethod();
		}).when(reader).readVmInstances(new AccountReference("MOCK", "mock-acct-a"));
		var admin = login(fixture.admin());
		var before = resourceRows();
		var pool = Executors.newFixedThreadPool(2);
		try {
			var first = pool.submit(() -> runner.run(tenant, id));
			assertThat(oldEntered.await(10, TimeUnit.SECONDS)).isTrue();
			runner.recoverExpired();
			assertThat(jobResult(id)).containsEntry("status", "RUNNING").containsEntry("execution_number", 1);
			elapseLease(tenant, id);
			runner.recoverExpired();
			assertThat(jobResult(id)).containsEntry("status", "FAILED").containsEntry("failure_code", "SYNC_EXECUTION_INTERRUPTED");
			mvc.perform(retry(admin, tenant, id, 1)).andExpect(status().isOk());
			var second = pool.submit(() -> runner.run(tenant, id));
			assertThat(newEntered.await(10, TimeUnit.SECONDS)).isTrue();
			oldRelease.countDown();
			first.get(10, TimeUnit.SECONDS);
			assertThat(jobResult(id)).containsEntry("status", "RUNNING").containsEntry("execution_number", 2)
					.containsEntry("failure_code", null);
			assertThat(resourceRows()).isEqualTo(before);
			assertThat(auditEvents(tenant, id)).extracting(row -> row.get("action"))
					.containsExactly("SYNC_EXECUTION_INTERRUPTED", "SYNC_JOB_RETRIED");
			newRelease.countDown();
			second.get(10, TimeUnit.SECONDS);
			assertThat(jobResult(id)).containsEntry("status", "SUCCEEDED").containsEntry("execution_number", 2);
			assertThat(resourceRows()).hasSize(3).noneMatch(row -> "vm-stale-execution".equals(row.get("external_resource_id")));
			assertThat(auditEvents(tenant, id)).extracting(row -> row.get("action"))
					.containsExactly("SYNC_EXECUTION_INTERRUPTED", "SYNC_JOB_RETRIED", "SYNC_EXECUTION_SUCCEEDED");
		} finally {
			oldRelease.countDown();
			newRelease.countDown();
			pool.shutdownNow();
			assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
		}
	}

	@Test
	void auditWriterRequiresAnExistingTransaction() {
		assertThatThrownBy(() -> audit.append(AuditEvent.cloudAccountRegistered(
				fixture.tenantA(), fixture.admin().id(), fixture.accountA())))
				.isInstanceOf(IllegalTransactionStateException.class);
	}

	@Test
	void auditInsertFailureRollsBackAccountRegistrationAndJobSubmission() throws Exception {
		long tenant = fixture.tenantA();
		long accountCount = jdbc.queryForObject("SELECT COUNT(*) FROM cloud_account WHERE tenant_id = ?", Long.class, tenant);
		insertBarrier.auditFault = new AuditFault(tenant, Action.CLOUD_ACCOUNT_REGISTERED, null);
		try {
			assertThatThrownBy(() -> accounts.registerMockAccount(tenant, fixture.admin().id(), "audit-rollback", "测试账号"))
					.isInstanceOf(AuditWriteException.class);
		} finally {
			insertBarrier.auditFault = null;
		}
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cloud_account WHERE tenant_id = ?", Long.class, tenant))
				.isEqualTo(accountCount);

		var admin = login(fixture.admin());
		insertBarrier.auditFault = new AuditFault(tenant, Action.SYNC_JOB_CREATED, null);
		try {
			assertError(mvc.perform(submit(admin, tenant, fixture.accountA(), "audit-rollback")), 500, "AUDIT_WRITE_FAILED");
		} finally {
			insertBarrier.auditFault = null;
		}
		assertThat(countJobs()).isZero();
		mvc.perform(submit(admin, tenant, fixture.accountA(), "audit-rollback")).andExpect(status().isCreated());
	}

	@Test
	void auditInsertFailureRollsBackRetryAndAllowsTheSameExecutionToBeRetried() throws Exception {
		long tenant = fixture.tenantA();
		long account = accounts.registerMockAccount(tenant, fixture.admin().id(), "mock-acct-fail", "读取失败").getId();
		long id = pending(account, "retry-audit-rollback");
		runner.run(tenant, id);
		var before = jobResult(id);
		var events = auditEvents(tenant, id);
		var admin = login(fixture.admin());
		insertBarrier.auditFault = new AuditFault(tenant, Action.SYNC_JOB_RETRIED, id);
		try {
			assertError(mvc.perform(retry(admin, tenant, id, 1)), 500, "AUDIT_WRITE_FAILED");
		} finally {
			insertBarrier.auditFault = null;
		}
		assertThat(jobResult(id)).isEqualTo(before);
		assertThat(auditEvents(tenant, id)).isEqualTo(events);
		mvc.perform(retry(admin, tenant, id, 1)).andExpect(status().isOk());
		assertThat(auditEvents(tenant, id)).extracting(row -> row.get("action"))
				.containsExactly("SYNC_EXECUTION_FAILED", "SYNC_JOB_RETRIED");
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void terminalAuditFailureRollsBackAndLeaseRecoveryContinuesWithOtherCandidates(boolean readFails) {
		long tenant = fixture.tenantA();
		long account = readFails
				? accounts.registerMockAccount(tenant, fixture.admin().id(), "mock-acct-fail", "读取失败").getId()
				: fixture.accountA();
		long id = pending(account, "terminal-audit-rollback");
		long other = pending(fixture.accountA(), "another-expired");
		var before = resourceRows();
		Action terminal = readFails ? Action.SYNC_EXECUTION_FAILED : Action.SYNC_EXECUTION_SUCCEEDED;
		insertBarrier.auditFault = new AuditFault(tenant, terminal, id);
		try {
			assertThatThrownBy(() -> runner.run(tenant, id))
					.isInstanceOf(AuditWriteException.class).hasRootCauseInstanceOf(SQLException.class);
		} finally {
			insertBarrier.auditFault = null;
		}
		assertThat(jobResult(id)).containsEntry("status", "RUNNING").containsEntry("execution_number", 1)
				.containsEntry("failure_code", null).containsEntry("resource_count", null);
		assertThat(resourceRows()).isEqualTo(before);
		assertThat(auditEvents(tenant, id)).isEmpty();

		assertThat(jobs.claim(tenant, other, 120)).isOne();
		elapseLease(tenant, id);
		elapseLease(tenant, other);
		insertBarrier.auditFault = new AuditFault(tenant, Action.SYNC_EXECUTION_INTERRUPTED, id);
		try {
			runner.recoverExpired();
		} finally {
			insertBarrier.auditFault = null;
		}
		assertThat(jobResult(id)).containsEntry("status", "RUNNING");
		assertThat(auditEvents(tenant, id)).isEmpty();
		assertThat(jobResult(other)).containsEntry("status", "FAILED");
		assertThat(auditEvents(tenant, other)).extracting(row -> row.get("action"))
				.containsExactly("SYNC_EXECUTION_INTERRUPTED");

		runner.recoverExpired();
		assertThat(jobResult(id)).containsEntry("status", "FAILED").containsEntry("failure_code", "SYNC_EXECUTION_INTERRUPTED");
		assertThat(auditEvents(tenant, id)).extracting(row -> row.get("action"))
				.containsExactly("SYNC_EXECUTION_INTERRUPTED");
	}

	@Test
	void concurrentAndRepeatedRecoveryProduceOnlyOneInterruptedEvent() throws Exception {
		long tenant = fixture.tenantA();
		long id = pending(fixture.accountA(), "concurrent-recovery");
		assertThat(jobs.claim(tenant, id, 120)).isOne();
		elapseLease(tenant, id);
		var pool = Executors.newFixedThreadPool(2);
		insertBarrier.completedExpiryUpdates.set(0);
		insertBarrier.expiryGate = new RetryGate(id, new CyclicBarrier(2));
		try {
			var first = pool.submit(runner::recoverExpired);
			var second = pool.submit(runner::recoverExpired);
			first.get(20, TimeUnit.SECONDS);
			second.get(20, TimeUnit.SECONDS);
		} finally {
			insertBarrier.expiryGate = null;
			pool.shutdownNow();
			assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
		}
		assertThat(insertBarrier.completedExpiryUpdates.get()).isEqualTo(2);
		runner.recoverExpired();
		assertThat(jobResult(id)).containsEntry("status", "FAILED");
		assertThat(auditEvents(tenant, id)).singleElement().satisfies(row -> assertThat(row)
				.containsEntry("action", "SYNC_EXECUTION_INTERRUPTED").containsEntry("reason_code", "SYNC_EXECUTION_INTERRUPTED")
				.containsEntry("actor_type", "SYSTEM").containsEntry("actor_user_id", null).containsEntry("execution_number", 1));
	}

	private List<Map<String, Object>> auditEvents(long tenantId, long id) {
		return jdbc.queryForList("""
				SELECT action, actor_type, actor_user_id, requested_by_user_id, outcome, reason_code, execution_number
				FROM audit_log WHERE tenant_id = ? AND target_type = 'SYNC_JOB' AND target_id = ? ORDER BY id
				""", tenantId, id);
	}

	private void elapseLease(long tenantId, long id) {
		assertThat(jdbc.update("""
				UPDATE sync_job SET execution_expires_at = UTC_TIMESTAMP(6) - INTERVAL 1 SECOND
				WHERE tenant_id = ? AND id = ? AND status = 'RUNNING'
				""", tenantId, id)).isOne();
	}

	private static MockHttpServletRequestBuilder retry(CsrfSession session, long tenant, long id, int number) {
		return post(RETRY, tenant, id).session(session.session()).header(session.headerName(), session.token())
				.contentType(MediaType.APPLICATION_JSON).content("{\"executionNumber\":" + number + "}");
	}

	private long pending(long accountId, String key) {
		jobs.insertPending(fixture.tenantA(), accountId, fixture.admin().id(), key);
		return jobs.selectByRequestForShare(fixture.tenantA(), accountId, fixture.admin().id(), key).id();
	}

	private Map<String, Object> jobResult(long id) {
		return jdbc.queryForMap("SELECT * FROM sync_job WHERE tenant_id = ? AND id = ?", fixture.tenantA(), id);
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

	private record AuditFault(long tenantId, Action action, Long targetId) {
		boolean matches(AuditLog row) {
			return tenantId == row.tenantId() && action == row.action() && (targetId == null || targetId == row.targetId());
		}
	}

	private record RetryGate(long id, CyclicBarrier barrier) {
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
		private volatile RetryGate retryGate;
		private volatile RetryGate expiryGate;
		private final AtomicInteger completedExpiryUpdates = new AtomicInteger();
		private volatile AuditFault auditFault;
		private volatile long failSuccessFor;
		private volatile boolean rejectedSuccess;

		void enable(String key) {
			gate = new Gate(key, new CyclicBarrier(2));
		}

		void disable() {
			gate = null;
		}

		void enableRetry(long id) {
			retryGate = new RetryGate(id, new CyclicBarrier(2));
		}

		void disableRetry() {
			retryGate = null;
		}

		@Override
		public Object intercept(Invocation invocation) throws Throwable {
			var statement = (MappedStatement) invocation.getArgs()[0];
			var fault = auditFault;
			if (fault != null && statement.getId().equals(AuditLogMapper.class.getName() + ".insert")
					&& invocation.getArgs()[1] instanceof AuditLog row && fault.matches(row)) {
				// Execute the actual insert with an invalid target ID so MySQL rejects it.
				invocation.getArgs()[1] = new AuditLog(row.tenantId(), row.actorType(), row.actorUserId(), row.action(),
						row.targetType(), -1, row.outcome(), row.reasonCode(), row.requestedByUserId(), row.executionNumber());
				return invocation.proceed();
			}
			var expiry = expiryGate;
			if (expiry != null && statement.getId().equals(SyncJobMapper.class.getName() + ".expire")
					&& Long.valueOf(expiry.id()).equals(((Map<?, ?>) invocation.getArgs()[1]).get("id"))) {
				expiry.barrier().await(10, TimeUnit.SECONDS);
				var result = invocation.proceed();
				completedExpiryUpdates.incrementAndGet();
				return result;
			}
			var retry = retryGate;
			if (retry != null && statement.getId().equals(SyncJobMapper.class.getName() + ".requeue")
					&& Long.valueOf(retry.id()).equals(((Map<?, ?>) invocation.getArgs()[1]).get("id"))) {
				retry.barrier().await(10, TimeUnit.SECONDS);
			}
			if (failSuccessFor != 0 && statement.getId().equals(SyncJobMapper.class.getName() + ".succeed")
					&& Long.valueOf(failSuccessFor).equals(((Map<?, ?>) invocation.getArgs()[1]).get("id"))) {
				return rejectSuccessUpdate(invocation);
			}
			Gate active = gate;
			if (active != null && statement.getId().equals(SyncJobMapper.class.getName() + ".insertPending")
					&& active.key().equals(((Map<?, ?>) invocation.getArgs()[1]).get("key"))) {
				assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
				active.barrier().await(10, TimeUnit.SECONDS);
			}
			return invocation.proceed();
		}

		@SuppressWarnings("unchecked")
		private Object rejectSuccessUpdate(Invocation invocation) throws Throwable {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
			var parameters = (Map<String, Object>) invocation.getArgs()[1];
			var connection = ((Executor) invocation.getTarget()).getTransaction().getConnection();
			try (var count = connection.prepareStatement("""
					SELECT COUNT(*) FROM cloud_resource WHERE tenant_id = ? AND external_resource_id IN ('vm-001', 'vm-002')
					""")) {
				count.setLong(1, (long) parameters.get("tenantId"));
				try (var rows = count.executeQuery()) {
					assertThat(rows.next()).isTrue();
					assertThat(rows.getInt(1)).isEqualTo(2);
				}
			}
			// Execute the real UPDATE, forcing MySQL to reject an out-of-range unsigned count.
			parameters.put("resourceCount", -1);
			try {
				invocation.proceed();
			} catch (Throwable error) {
				assertThat(NestedExceptionUtils.getMostSpecificCause(error)).isInstanceOfSatisfying(SQLException.class,
						sql -> assertThat(sql.getErrorCode()).isEqualTo(1264));
				rejectedSuccess = true;
				throw error;
			}
			throw new AssertionError("MySQL accepted a negative resource count");
		}

		private record Gate(String key, CyclicBarrier barrier) {
		}
	}
}
