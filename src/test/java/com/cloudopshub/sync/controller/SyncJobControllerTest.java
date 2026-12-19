package com.cloudopshub.sync.controller;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import com.cloudopshub.audit.entity.AuditEvent;
import com.cloudopshub.audit.service.AuditLogWriter;
import com.cloudopshub.common.observability.SyncMetrics;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.AccountReference;
import com.cloudopshub.cloudaccount.service.CloudAccountService;
import com.cloudopshub.identity.security.ApiSecurityConfiguration;
import com.cloudopshub.identity.security.PasswordHashConfiguration;
import com.cloudopshub.identity.security.PlatformUserDetails;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.sync.mapper.SyncJobMapper;
import com.cloudopshub.sync.mapper.SyncJobMapper.SyncJobResultRow;
import com.cloudopshub.sync.mapper.SyncJobMapper.SyncJobRow;
import com.cloudopshub.sync.service.SyncJobService;
import com.cloudopshub.tenant.entity.TenantMember;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.mapper.TenantMemberMapper;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(SyncJobController.class)
@Import({SyncJobService.class, TenantMemberService.class, ApiSecurityConfiguration.class, PasswordHashConfiguration.class})
class SyncJobControllerTest {
	private static final String ENDPOINT = "/api/v1/tenants/{tenantId}/cloud-accounts/{cloudAccountId}/sync-jobs";
	private static final String LIST_ENDPOINT = "/api/v1/tenants/{tenantId}/sync-jobs";
	private static final String RETRY_ENDPOINT = LIST_ENDPOINT + "/{jobId}/retry";
	private static final long TENANT = 9007199254740993L;
	private static final long ACCOUNT = 9007199254740992L;
	private static final long CALLER = 7L;
	private static final String KEY = "Request-007";
	private static final PlatformUserDetails USER = new PlatformUserDetails(CALLER, "test-admin", "test-only");
	private static final String RESPONSE = """
			{"syncJobId":"9007199254740995","tenantId":"9007199254740993","cloudAccountId":"9007199254740992",
			 "requestedByUserId":"7","status":"PENDING","createdAt":"2026-12-11T05:01:02.123456Z"}
			""";
	private final MockMvc mvc;
	private final SyncJobService service;

	@MockitoBean private SyncJobMapper jobs;
	@MockitoBean private AuditLogWriter audit;
	@MockitoBean private SyncMetrics syncMetrics;
	@MockitoBean private CloudAccountService accounts;
	@MockitoBean private TenantMemberMapper members;
	@MockitoBean private PlatformUserService users;
	@MockitoBean private UserDetailsService userDetails;

	@Autowired
	SyncJobControllerTest(MockMvc mvc, SyncJobService service) {
		this.mvc = mvc;
		this.service = service;
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void writesBeforeLookUpAndReturnsTheSameScopedJobOnReplay(boolean created) throws Exception {
		allowAccount();
		when(jobs.selectByRequestForShare(TENANT, ACCOUNT, CALLER, KEY)).thenReturn(new SyncJobRow(9007199254740995L,
				TENANT, ACCOUNT, CALLER, "PENDING", LocalDateTime.parse("2026-12-11T05:01:02.123456")));
		if (!created) {
			doThrow(duplicate("sync_job.uk_sync_job_request")).when(jobs).insertPending(TENANT, ACCOUNT, CALLER, KEY);
		}
		mvc.perform(request().header("Idempotency-Key", KEY).header("X-User-Id", 123).param("userId", "123")
					.with(user(USER)).with(csrf().asHeader()))
				.andExpect(status().is(created ? 201 : 200)).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json(RESPONSE, JsonCompareMode.STRICT));
		var order = inOrder(members, accounts, jobs, audit);
		order.verify(members).selectByTenantAndUser(TENANT, CALLER);
		order.verify(accounts).findAccountReference(TENANT, ACCOUNT);
		order.verify(jobs).insertPending(TENANT, ACCOUNT, CALLER, KEY);
		order.verify(jobs).selectByRequestForShare(TENANT, ACCOUNT, CALLER, KEY);
		if (created) {
			order.verify(audit).append(AuditEvent.syncJobCreated(TENANT, 9007199254740995L, CALLER));
		} else {
			verifyNoInteractions(audit);
		}
	}

	@Test
	void retryAuditsAuthenticatedCallerSeparatelyFromOriginalRequester() throws Exception {
		stubRole(TenantRole.ADMIN);
		when(jobs.requeue(eq(TENANT), eq(ACCOUNT), eq(1), eq(3), anyList())).thenReturn(1);
		when(jobs.findRequesterUserId(TENANT, ACCOUNT)).thenReturn(99L);
		mvc.perform(post(RETRY_ENDPOINT, TENANT, ACCOUNT).contentType(MediaType.APPLICATION_JSON)
				.content("{\"executionNumber\":1,\"actorUserId\":42}").with(user(USER)).with(csrf().asHeader()))
				.andExpect(status().isOk());
		verify(audit).append(AuditEvent.syncJobRetried(TENANT, ACCOUNT, CALLER, 99L, 1));
	}

	@Test
	void unrelatedUniqueErrorsAreNotTreatedAsReplay() {
		allowAccount();
		var failure = duplicate("sync_job.PRIMARY");
		doThrow(failure).when(jobs).insertPending(TENANT, ACCOUNT, CALLER, KEY);
		assertThatThrownBy(() -> service.submit(TENANT, ACCOUNT, CALLER, KEY)).isSameAs(failure);
	}

	@Test
	void csrfAndTrustBoundaryPreventAnonymousAndForgedRequests() throws Exception {
		error(mvc.perform(request().with(csrf().asHeader()).header("X-User-Id", CALLER)), 401, "AUTHENTICATION_REQUIRED");
		error(mvc.perform(request().with(user("untrusted")).with(csrf().asHeader())), 401, "AUTHENTICATION_REQUIRED");
		error(mvc.perform(request().with(user(USER)).header("Idempotency-Key", KEY)), 403, "CSRF_INVALID");
		verifyNoInteractions(members, accounts, jobs);
	}

	@Test
	void memberCanListResultsAndIdsStayStrings() throws Exception {
		stubRole(TenantRole.MEMBER);
		var time = LocalDateTime.parse("2026-12-11T05:01:02.123456");
		when(jobs.listRecent(TENANT, 20)).thenReturn(List.of(
				new SyncJobResultRow(9007199254740995L, TENANT, ACCOUNT, CALLER, "FAILED", time, time,
						time.plusSeconds(1), null, "CLOUD_READ_FAILED", 1)));
		mvc.perform(get(LIST_ENDPOINT, TENANT).with(user(USER)).param("userId", "123"))
				.andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("""
						{"items":[{"syncJobId":"9007199254740995","tenantId":"9007199254740993",
						"cloudAccountId":"9007199254740992","requestedByUserId":"7","status":"FAILED",
						"createdAt":"2026-12-11T05:01:02.123456Z","startedAt":"2026-12-11T05:01:02.123456Z",
						"finishedAt":"2026-12-11T05:01:03.123456Z","resourceCount":null,"failureCode":"CLOUD_READ_FAILED",
						"executionNumber":1,"retryable":true}]}
						""", JsonCompareMode.STRICT));
	}

	@Test
	void invalidAndUnauthorizedListsDoNotQueryJobs() throws Exception {
		error(mvc.perform(get(LIST_ENDPOINT, "0").header("X-User-Id", CALLER)), 401, "AUTHENTICATION_REQUIRED");
		error(mvc.perform(get(LIST_ENDPOINT, "0").with(user(USER))), 400, "INVALID_TENANT_ID");
		error(mvc.perform(get(LIST_ENDPOINT, TENANT).with(user(USER)).param("limit", "101")), 400, "INVALID_QUERY_PARAMETERS");
		error(mvc.perform(get(LIST_ENDPOINT, TENANT).with(user(USER))), 403, "TENANT_MEMBERSHIP_REQUIRED");
		verifyNoInteractions(accounts, jobs);
	}

	@Test
	void retryRequiresSessionCsrfAndTenantAdmin() throws Exception {
		var path = post(RETRY_ENDPOINT, TENANT, ACCOUNT).contentType(MediaType.APPLICATION_JSON).content("{\"executionNumber\":1}");
		error(mvc.perform(path.with(csrf().asHeader())), 401, "AUTHENTICATION_REQUIRED");
		error(mvc.perform(post(RETRY_ENDPOINT, TENANT, ACCOUNT).with(user(USER)).contentType(MediaType.APPLICATION_JSON)
				.content("{\"executionNumber\":1}")), 403, "CSRF_INVALID");
		stubRole(TenantRole.MEMBER);
		error(mvc.perform(path.with(user(USER))), 403, "TENANT_ADMIN_REQUIRED");
		verifyNoInteractions(accounts, jobs);
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{\"executionNumber\":0}", "{\"executionNumber\":1.0}",
			"{\"executionNumber\":\"1\"}", "{\"executionNumber\":2147483648}", "{"})
	void retryRequiresAnIntegerExecutionNumber(String body) throws Exception {
		error(mvc.perform(post(RETRY_ENDPOINT, TENANT, ACCOUNT).with(user(USER)).with(csrf().asHeader())
				.contentType(MediaType.APPLICATION_JSON).content(body)), 400, "INVALID_SYNC_JOB_EXECUTION_NUMBER");
		verifyNoInteractions(members, accounts, jobs);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void nonAdminsCannotLookUpAccountsOrWrite(boolean isMember) throws Exception {
		if (isMember) stubRole(TenantRole.MEMBER);
		error(mvc.perform(request().with(user(USER)).with(csrf().asHeader()).header("Idempotency-Key", KEY)),
				403, "TENANT_ADMIN_REQUIRED");
		verifyNoInteractions(accounts, jobs);
	}

	@Test
	void missingAccountIsNotFoundWithoutWriting() throws Exception {
		stubRole(TenantRole.ADMIN);
		error(mvc.perform(request().with(user(USER)).with(csrf().asHeader()).header("Idempotency-Key", KEY)),
				404, "CLOUD_ACCOUNT_NOT_FOUND");
		verifyNoInteractions(jobs);
	}

	@ParameterizedTest
	@CsvSource({"0,1,INVALID_TENANT_ID", "1,02,INVALID_CLOUD_ACCOUNT_ID", "1,9223372036854775808,INVALID_CLOUD_ACCOUNT_ID"})
	void validatesCanonicalPathIds(String tenant, String account, String code) throws Exception {
		error(mvc.perform(post(ENDPOINT, tenant, account).with(user(USER)).with(csrf().asHeader()).header("Idempotency-Key", KEY)),
				400, code);
		verifyNoInteractions(members, accounts, jobs);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"with spaces", "重复", "abc,def", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
	void validatesIdempotencyHeader(String key) throws Exception {
		var request = request().with(user(USER)).with(csrf().asHeader());
		if (key != null) request.header("Idempotency-Key", key);
		error(mvc.perform(request), 400, "INVALID_IDEMPOTENCY_KEY");
		verifyNoInteractions(members, accounts, jobs);
	}

	@Test
	void rejectsMultipleHeaderValues() throws Exception {
		error(mvc.perform(request().with(user(USER)).with(csrf().asHeader()).header("Idempotency-Key", KEY, KEY)),
				400, "INVALID_IDEMPOTENCY_KEY");
		verifyNoInteractions(members, accounts, jobs);
	}

	private void allowAccount() {
		stubRole(TenantRole.ADMIN);
		when(accounts.findAccountReference(TENANT, ACCOUNT)).thenReturn(Optional.of(new AccountReference("MOCK", "mock-acct-a")));
	}

	private void stubRole(TenantRole role) {
		var member = new TenantMember();
		member.setRole(role);
		when(members.selectByTenantAndUser(TENANT, CALLER)).thenReturn(member);
	}

	private static MockHttpServletRequestBuilder request() {
		return post(ENDPOINT, TENANT, ACCOUNT);
	}

	private static DuplicateKeyException duplicate(String key) {
		return new DuplicateKeyException("Duplicate", new SQLException("Duplicate entry 'fixture' for key '" + key + "'", "23000", 1062));
	}

	private static void error(ResultActions result, int expectedStatus, String code) throws Exception {
		result.andExpect(status().is(expectedStatus)).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.code").value(code)).andExpect(jsonPath("$.message").isNotEmpty());
	}
}
