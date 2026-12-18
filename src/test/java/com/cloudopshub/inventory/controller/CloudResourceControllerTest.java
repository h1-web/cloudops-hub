package com.cloudopshub.inventory.controller;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import com.cloudopshub.audit.service.AuditLogWriter;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.AccountReference;
import com.cloudopshub.cloudaccount.service.CloudAccountService;
import com.cloudopshub.identity.security.ApiSecurityConfiguration;
import com.cloudopshub.identity.security.PasswordHashConfiguration;
import com.cloudopshub.identity.security.PlatformUserDetails;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.inventory.mapper.CloudResourceMapper;
import com.cloudopshub.inventory.mapper.CloudResourceMapper.ResourceRow;
import com.cloudopshub.inventory.service.CloudResourceQueryService;
import com.cloudopshub.tenant.entity.TenantMember;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.mapper.TenantMemberMapper;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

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

@WebMvcTest(CloudResourceController.class)
@Import({CloudResourceQueryService.class, TenantMemberService.class, ApiSecurityConfiguration.class,
		PasswordHashConfiguration.class})
class CloudResourceControllerTest {
	private static final String ENDPOINT = "/api/v1/tenants/{tenantId}/resources";
	private static final long TENANT_ID = 9007199254740993L;
	private static final long ACCOUNT_ID = 9007199254740992L;
	private static final long CALLER_ID = 7;
	private static final PlatformUserDetails CALLER = new PlatformUserDetails(CALLER_ID, "caller", "test-only");
	private final MockMvc mvc;

	@MockitoBean
	private CloudResourceMapper resources;
	@MockitoBean
	private CloudAccountService accounts;
	@MockitoBean
	private TenantMemberMapper members;
	@MockitoBean
	private PlatformUserService users;
	@MockitoBean
	private UserDetailsService userDetails;
	@MockitoBean
	private AuditLogWriter auditLogWriter;

	@Autowired
	CloudResourceControllerTest(MockMvc mvc) {
		this.mvc = mvc;
	}

	@ParameterizedTest
	@EnumSource(TenantRole.class)
	void tenantMembersCanReadWithExactIdsAndTrustedIdentity(TenantRole role) throws Exception {
		stubMember(role);
		when(accounts.findAccountReference(TENANT_ID, ACCOUNT_ID)).thenReturn(Optional.of(new AccountReference("MOCK", "mock-acct-a")));
		when(resources.selectTenantPage(TENANT_ID, ACCOUNT_ID, "mock-cn-north", "RUNNING", Long.MAX_VALUE, 2))
				.thenReturn(List.of(row(9007199254740993L), row(9007199254740992L)));

		mvc.perform(request().param("cloudAccountId", Long.toString(ACCOUNT_ID)).param("region", "mock-cn-north")
					.param("status", "RUNNING").param("beforeId", Long.toString(Long.MAX_VALUE)).param("limit", "1")
					.header("X-User-Id", 99).param("userId", "99"))
				.andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("""
						{"items":[{"tenantId":"9007199254740993","resourceId":"9007199254740993",
						"cloudAccountId":"9007199254740992","accountDisplayName":"甲账号","resourceType":"VM_INSTANCE",
						"externalResourceId":"vm-Case-A","displayName":"甲主机","region":"mock-cn-north",
						"status":"RUNNING","lastSeenAt":"2026-12-10T02:00:00.123456Z"}],"nextCursor":"9007199254740993"}
						""", JsonCompareMode.STRICT));

		var order = inOrder(members, accounts, resources);
		order.verify(members).selectByTenantAndUser(TENANT_ID, CALLER_ID);
		order.verify(accounts).findAccountReference(TENANT_ID, ACCOUNT_ID);
		order.verify(resources).selectTenantPage(TENANT_ID, ACCOUNT_ID, "mock-cn-north", "RUNNING", Long.MAX_VALUE, 2);
	}

	@Test
	void nonMemberIsRejectedBeforeLookingUpTheAccountOrResources() throws Exception {
		expectError(mvc.perform(request().param("cloudAccountId", "501")), 403, "TENANT_MEMBERSHIP_REQUIRED");
		verify(members).selectByTenantAndUser(TENANT_ID, CALLER_ID);
		verifyNoInteractions(accounts, resources);
	}

	@Test
	void accountMissingFromTheScopeReturnsTheContractErrorWithoutQueryingResources() throws Exception {
		stubMember(TenantRole.MEMBER);
		mvc.perform(request().param("cloudAccountId", "501"))
				.andExpect(status().isNotFound()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("""
						{"code":"CLOUD_ACCOUNT_NOT_FOUND","message":"云账号不存在"}
						""", JsonCompareMode.STRICT));
		verify(accounts).findAccountReference(TENANT_ID, 501L);
		verifyNoInteractions(resources);
	}

	@Test
	void anonymousOrUnrecognizedIdentityCannotQueryIncludingWithForgedId() throws Exception {
		expectError(mvc.perform(get(ENDPOINT, "bad").header("X-User-Id", CALLER_ID)), 401, "AUTHENTICATION_REQUIRED");
		expectError(mvc.perform(get(ENDPOINT, TENANT_ID).with(user("untrusted"))), 401, "AUTHENTICATION_REQUIRED");
		verifyNoInteractions(members, accounts, resources);
	}

	@ParameterizedTest
	@ValueSource(strings = {"abc", "01", "0", "-1", "9223372036854775808"})
	void rejectsInvalidTenantId(String tenantId) throws Exception {
		expectError(mvc.perform(get(ENDPOINT, tenantId).with(user(CALLER))), 400, "INVALID_TENANT_ID");
		verifyNoInteractions(members, accounts, resources);
	}

	@ParameterizedTest
	@CsvSource({"cloudAccountId,01", "cloudAccountId,''", "cloudAccountId,9223372036854775808", "beforeId,-1",
			"beforeId,9223372036854775808", "region,Mock-cn-north", "region,mock--north", "region,mock-", "region,''",
			"status,running", "status,DELETED", "status,''", "limit,0", "limit,101", "limit,1.5"})
	void rejectsInvalidQueryParameters(String name, String value) throws Exception {
		expectError(mvc.perform(request().param(name, value)), 400, "INVALID_QUERY_PARAMETERS");
		verifyNoInteractions(members, accounts, resources);
	}

	@Test
	void noMatchReturnsEmptyListAndUsesDefaultLimit() throws Exception {
		stubMember(TenantRole.MEMBER);
		mvc.perform(request().param("region", "mock-no-match").param("status", "UNKNOWN"))
				.andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("{\"items\":[],\"nextCursor\":null}", JsonCompareMode.STRICT));
		verify(resources).selectTenantPage(TENANT_ID, null, "mock-no-match", "UNKNOWN", null, 21);
		verifyNoInteractions(accounts);
	}

	@Test
	void exactFullPageHasNoCursorAndMaximumLimitFetchesOneExtraRow() throws Exception {
		stubMember(TenantRole.MEMBER);
		when(resources.selectTenantPage(TENANT_ID, null, null, null, null, 2)).thenReturn(List.of(row(1)));
		mvc.perform(request().param("limit", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.nextCursor").value(org.hamcrest.Matchers.nullValue()));
		mvc.perform(request().param("limit", "100")).andExpect(status().isOk());
		verify(resources).selectTenantPage(TENANT_ID, null, null, null, null, 101);
	}

	private void stubMember(TenantRole role) {
		var member = new TenantMember();
		member.setRole(role);
		when(members.selectByTenantAndUser(TENANT_ID, CALLER_ID)).thenReturn(member);
	}

	private MockHttpServletRequestBuilder request() {
		return get(ENDPOINT, TENANT_ID).with(user(CALLER));
	}

	private static ResourceRow row(long id) {
		return new ResourceRow(TENANT_ID, id, ACCOUNT_ID, "甲账号", "VM_INSTANCE", "vm-Case-A", "甲主机", "mock-cn-north",
				"RUNNING", LocalDateTime.parse("2026-12-10T02:00:00.123456"));
	}

	private static void expectError(ResultActions response, int expectedStatus, String code) throws Exception {
		response.andExpect(status().is(expectedStatus)).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.code").value(code)).andExpect(jsonPath("$.message").isNotEmpty());
	}
}
