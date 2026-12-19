package com.cloudopshub.audit.controller;

import java.time.LocalDateTime;
import java.util.List;

import com.cloudopshub.audit.entity.AuditEvent.Action;
import com.cloudopshub.audit.entity.AuditEvent.ActorType;
import com.cloudopshub.audit.entity.AuditEvent.FailureReason;
import com.cloudopshub.audit.entity.AuditEvent.Outcome;
import com.cloudopshub.audit.entity.AuditEvent.TargetType;
import com.cloudopshub.audit.service.AuditLogWriter;
import com.cloudopshub.common.observability.SyncMetrics;
import com.cloudopshub.audit.mapper.AuditLogMapper;
import com.cloudopshub.audit.mapper.AuditLogMapper.AuditLogRow;
import com.cloudopshub.audit.service.AuditLogQueryService;
import com.cloudopshub.identity.security.ApiSecurityConfiguration;
import com.cloudopshub.identity.security.PasswordHashConfiguration;
import com.cloudopshub.identity.security.PlatformUserDetails;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.tenant.entity.TenantMember;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.mapper.TenantMemberMapper;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuditLogController.class)
@Import({AuditLogQueryService.class, TenantMemberService.class, ApiSecurityConfiguration.class, PasswordHashConfiguration.class})
class AuditLogControllerTest {
	private static final String ENDPOINT = "/api/v1/tenants/{tenantId}/audit-logs";
	private static final long TENANT = 9007199254740993L;
	private static final long CALLER = 9007199254740995L;
	private static final long REQUESTER = 9007199254740996L;
	private static final PlatformUserDetails CALLER_DETAILS = new PlatformUserDetails(CALLER, "audit-admin", "test-only");
	private static final LocalDateTime TIME = LocalDateTime.parse("2026-12-12T02:15:04.123456");
	private final MockMvc mvc;

	@MockitoBean private AuditLogMapper auditLogs;
	@MockitoBean private TenantMemberMapper members;
	@MockitoBean private PlatformUserService users;
	@MockitoBean private UserDetailsService userDetails;
	@MockitoBean private AuditLogWriter auditLogWriter;
	@MockitoBean private SyncMetrics syncMetrics;

	@Autowired
	AuditLogControllerTest(MockMvc mvc) {
		this.mvc = mvc;
	}

	@Test
	void adminUsesDefaultLimitAndReceivesOnlyApprovedFieldsWithExactIds() throws Exception {
		allow(TenantRole.ADMIN);
		when(auditLogs.selectTenantPage(TENANT, null, null, null, null, null, null, 21)).thenReturn(List.of(
				retryRow(9007199254741003L),
				new AuditLogRow(9007199254741002L, TENANT, TIME, ActorType.SYSTEM, null,
						Action.SYNC_EXECUTION_INTERRUPTED, TargetType.SYNC_JOB, Long.MAX_VALUE, REQUESTER, 1,
						Outcome.FAILED, FailureReason.SYNC_EXECUTION_INTERRUPTED),
				new AuditLogRow(9007199254741001L, TENANT, TIME, ActorType.USER, CALLER, Action.CLOUD_ACCOUNT_REGISTERED,
						TargetType.CLOUD_ACCOUNT, 22L, null, 0, Outcome.SUCCEEDED, null)));

		mvc.perform(get(ENDPOINT, TENANT).with(user(CALLER_DETAILS))
					.header("X-User-Id", "99").param("userId", "99").param("role", "MEMBER"))
				.andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("""
						{"items":[
						  {"auditLogId":"9007199254741003","tenantId":"9007199254740993","occurredAt":"2026-12-12T02:15:04.123456Z",
						   "actorType":"USER","actorUserId":"9007199254740995","action":"SYNC_JOB_RETRIED","targetType":"SYNC_JOB",
						   "targetId":"9223372036854775807","requestedByUserId":"9007199254740996","executionNumber":1,
						   "outcome":"SUCCEEDED","reasonCode":null},
						  {"auditLogId":"9007199254741002","tenantId":"9007199254740993","occurredAt":"2026-12-12T02:15:04.123456Z",
						   "actorType":"SYSTEM","actorUserId":null,"action":"SYNC_EXECUTION_INTERRUPTED","targetType":"SYNC_JOB",
						   "targetId":"9223372036854775807","requestedByUserId":"9007199254740996","executionNumber":1,
						   "outcome":"FAILED","reasonCode":"SYNC_EXECUTION_INTERRUPTED"},
						  {"auditLogId":"9007199254741001","tenantId":"9007199254740993","occurredAt":"2026-12-12T02:15:04.123456Z",
						   "actorType":"USER","actorUserId":"9007199254740995","action":"CLOUD_ACCOUNT_REGISTERED",
						   "targetType":"CLOUD_ACCOUNT","targetId":"22","requestedByUserId":null,"executionNumber":null,
						   "outcome":"SUCCEEDED","reasonCode":null}
						],"nextCursor":null}
						""", JsonCompareMode.STRICT));
		var order = inOrder(members, auditLogs);
		order.verify(members).selectByTenantAndUser(TENANT, CALLER);
		order.verify(auditLogs).selectTenantPage(TENANT, null, null, null, null, null, null, 21);
	}

	@Test
	void lookaheadReturnsLastVisibleIdAndAnExactlyFullLastPageHasNoCursor() throws Exception {
		allow(TenantRole.ADMIN);
		long first = 9007199254741003L;
		long last = first - 1;
		when(auditLogs.selectTenantPage(TENANT, Long.MAX_VALUE, null, null, null, null, null, 2)).thenReturn(List.of(retryRow(first), retryRow(last)));
		when(auditLogs.selectTenantPage(TENANT, first, null, null, null, null, null, 2)).thenReturn(List.of(retryRow(last)));
		mvc.perform(get(ENDPOINT, TENANT).with(user(CALLER_DETAILS)).param("limit", "1")
					.param("beforeId", Long.toString(Long.MAX_VALUE)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].auditLogId").value(Long.toString(first)))
				.andExpect(jsonPath("$.nextCursor").value(Long.toString(first)));
		mvc.perform(get(ENDPOINT, TENANT).with(user(CALLER_DETAILS)).param("limit", "1")
					.param("beforeId", Long.toString(first)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].auditLogId").value(Long.toString(last)))
				.andExpect(jsonPath("$.nextCursor").value(org.hamcrest.Matchers.nullValue()));
	}

	@Test
	void maximumLimitAndEmptyPage() throws Exception {
		allow(TenantRole.ADMIN);
		when(auditLogs.selectTenantPage(TENANT, null, null, null, null, null, null, 101)).thenReturn(List.of());
		mvc.perform(get(ENDPOINT, TENANT).with(user(CALLER_DETAILS)).param("limit", "100"))
				.andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("{\"items\":[],\"nextCursor\":null}", JsonCompareMode.STRICT));
		verify(auditLogs).selectTenantPage(TENANT, null, null, null, null, null, null, 101);
	}

	@Test
	void rejectsAnonymousAndUntrustedPrincipalBeforeLookingUpMembership() throws Exception {
		error(mvc.perform(get(ENDPOINT, TENANT).header("X-User-Id", CALLER)), 401, "AUTHENTICATION_REQUIRED");
		error(mvc.perform(get(ENDPOINT, TENANT).with(user("audit-admin")).header("X-User-Id", CALLER)),
				401, "AUTHENTICATION_REQUIRED");
		verifyNoInteractions(members, auditLogs);
	}

	@ParameterizedTest
	@CsvSource({"9007199254740993,MEMBER", "101,OTHER_TENANT", "9223372036854775807,MISSING_TENANT"})
	void memberOutsiderAndMissingTenantHaveIdenticalDenials(long tenantId, String scenario) throws Exception {
		if (scenario.equals("MEMBER")) allow(TenantRole.MEMBER);
		else if (scenario.equals("OTHER_TENANT")) allow(TenantRole.ADMIN);
		error(mvc.perform(get(ENDPOINT, tenantId).with(user(CALLER_DETAILS)).param("role", "ADMIN")
					.param("userId", "99").header("X-User-Id", "99")), 403, "TENANT_ADMIN_REQUIRED")
				.andExpect(content().json("""
						{"code":"TENANT_ADMIN_REQUIRED","message":"需要目标企业的管理员权限"}
						""", JsonCompareMode.STRICT));
		verify(members).selectByTenantAndUser(tenantId, CALLER);
		verifyNoInteractions(auditLogs);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "01", "bad", "9223372036854775808"})
	void rejectsInvalidTenantAndCursor(String invalid) throws Exception {
		error(mvc.perform(get(ENDPOINT, invalid).with(user(CALLER_DETAILS))), 400, "INVALID_TENANT_ID");
		error(mvc.perform(get(ENDPOINT, TENANT).with(user(CALLER_DETAILS)).param("beforeId", invalid)),
				400, "INVALID_QUERY_PARAMETERS");
		verifyNoInteractions(members, auditLogs);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "0", "-1", "101", "1.5", "2147483648"})
	void rejectsInvalidLimit(String limit) throws Exception {
		error(mvc.perform(get(ENDPOINT, TENANT).with(user(CALLER_DETAILS)).param("limit", limit)),
				400, "INVALID_QUERY_PARAMETERS");
		verifyNoInteractions(members, auditLogs);
	}

	@Test
	void rejectsExplicitlyEmptyCursor() throws Exception {
		error(mvc.perform(get(ENDPOINT, TENANT).with(user(CALLER_DETAILS)).param("beforeId", "")),
				400, "INVALID_QUERY_PARAMETERS");
		verifyNoInteractions(members, auditLogs);
	}

	@Test
	void forwardsParsedFiltersToTheQueryAndKeepsPaginationShape() throws Exception {
		allow(TenantRole.ADMIN);
		var from = LocalDateTime.parse("2026-12-12T02:15:04.123456");
		var to = LocalDateTime.parse("2026-12-12T03:15:04.123456");
		when(auditLogs.selectTenantPage(TENANT, null, Action.SYNC_JOB_RETRIED, Outcome.SUCCEEDED,
				TargetType.SYNC_JOB, from, to, 21)).thenReturn(List.of(retryRow(9007199254741003L)));

		mvc.perform(get(ENDPOINT, TENANT).with(user(CALLER_DETAILS))
				.param("action", "SYNC_JOB_RETRIED").param("outcome", "SUCCEEDED")
				.param("targetType", "SYNC_JOB")
				.param("occurredFrom", "2026-12-12T02:15:04.123456Z")
				.param("occurredTo", "2026-12-12T03:15:04.123456Z"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].action").value("SYNC_JOB_RETRIED"));
		verify(auditLogs).selectTenantPage(TENANT, null, Action.SYNC_JOB_RETRIED, Outcome.SUCCEEDED,
				TargetType.SYNC_JOB, from, to, 21);
	}

	@Test
	void acceptsOffsetTimestampsAndNormalizesThemToUtc() throws Exception {
		allow(TenantRole.ADMIN);
		var from = LocalDateTime.parse("2026-12-12T02:15:04.123456");
		when(auditLogs.selectTenantPage(TENANT, null, null, null, null, from, null, 21)).thenReturn(List.of());

		mvc.perform(get(ENDPOINT, TENANT).with(user(CALLER_DETAILS))
				.param("occurredFrom", "2026-12-12T10:15:04.123456+08:00"))
				.andExpect(status().isOk());
		verify(auditLogs).selectTenantPage(TENANT, null, null, null, null, from, null, 21);
	}

	@ParameterizedTest
	@CsvSource({
			"action, NOT_AN_ACTION",
			"outcome, MAYBE",
			"targetType, USERS",
			"occurredFrom, not-a-time",
			"occurredTo, 2026-12-12 02:15:04"
	})
	void rejectsInvalidFilterValuesWithoutQuerying(String parameter, String value) throws Exception {
		error(mvc.perform(get(ENDPOINT, TENANT).with(user(CALLER_DETAILS)).param(parameter, value)),
				400, "INVALID_QUERY_PARAMETERS");
		verifyNoInteractions(members, auditLogs);
	}

	@Test
	void rejectsReversedOrExplicitlyEmptyTimeRange() throws Exception {
		error(mvc.perform(get(ENDPOINT, TENANT).with(user(CALLER_DETAILS))
				.param("occurredFrom", "2026-12-13T00:00:00Z").param("occurredTo", "2026-12-12T00:00:00Z")),
				400, "INVALID_QUERY_PARAMETERS");
		error(mvc.perform(get(ENDPOINT, TENANT).with(user(CALLER_DETAILS)).param("action", "")),
				400, "INVALID_QUERY_PARAMETERS");
		error(mvc.perform(get(ENDPOINT, TENANT).with(user(CALLER_DETAILS)).param("occurredFrom", "")),
				400, "INVALID_QUERY_PARAMETERS");
		verifyNoInteractions(members, auditLogs);
	}

	private static AuditLogRow retryRow(long id) {
		return new AuditLogRow(id, TENANT, TIME, ActorType.USER, CALLER, Action.SYNC_JOB_RETRIED,
				TargetType.SYNC_JOB, Long.MAX_VALUE, REQUESTER, 1, Outcome.SUCCEEDED, null);
	}

	private void allow(TenantRole role) {
		var member = new TenantMember();
		member.setRole(role);
		when(members.selectByTenantAndUser(TENANT, CALLER)).thenReturn(member);
	}

	private static ResultActions error(ResultActions result, int httpStatus, String code) throws Exception {
		return result.andExpect(status().is(httpStatus)).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.code").value(code)).andExpect(jsonPath("$.message").isString());
	}
}
