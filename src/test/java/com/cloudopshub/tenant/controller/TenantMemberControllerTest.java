package com.cloudopshub.tenant.controller;

import com.cloudopshub.identity.security.PlatformUserPrincipal;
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
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TenantMemberController.class)
@Import(TenantMemberService.class)
class TenantMemberControllerTest {

	private static final String ENDPOINT = "/api/v1/tenants/{tenantId}/members/me";
	private static final long XIAOLIN_ID = 1001L;
	private static final PlatformUserPrincipal XIAOLIN = new PlatformUserPrincipal(XIAOLIN_ID);

	private final MockMvc mockMvc;

	@MockitoBean
	private TenantMemberMapper tenantMemberMapper;

	@Autowired
	TenantMemberControllerTest(MockMvc mockMvc) {
		this.mockMvc = mockMvc;
	}

	@ParameterizedTest
	@CsvSource({"101,ADMIN", "102,MEMBER"})
	void returnsTheCallersRoleInTheRequestedTenant(long tenantId, TenantRole role) throws Exception {
		TenantMember member = new TenantMember();
		member.setTenantId(tenantId);
		member.setUserId(XIAOLIN_ID);
		member.setRole(role);
		when(tenantMemberMapper.selectByTenantAndUser(tenantId, XIAOLIN_ID)).thenReturn(member);

		mockMvc.perform(get(ENDPOINT, tenantId).principal(XIAOLIN))
				.andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("""
						{"tenantId":%d,"role":"%s"}
						""".formatted(tenantId, role), JsonCompareMode.STRICT));
		verify(tenantMemberMapper).selectByTenantAndUser(tenantId, XIAOLIN_ID);
		verifyNoMoreInteractions(tenantMemberMapper);
	}

	@ParameterizedTest(name = "{1}")
	@CsvSource({"103, tenant without membership", "999, nonexistent tenant"})
	void deniesBothMissingMembershipAndNonexistentTenant(long tenantId, String scenario) throws Exception {
		expectMembershipRequired(mockMvc.perform(get(ENDPOINT, tenantId).principal(XIAOLIN)));
		verify(tenantMemberMapper).selectByTenantAndUser(tenantId, XIAOLIN_ID);
		verifyNoMoreInteractions(tenantMemberMapper);
	}

	@ParameterizedTest
	@ValueSource(strings = {"abc", "0", "-1", "9223372036854775808"})
	void rejectsInvalidTenantIdForAuthenticatedCaller(String tenantId) throws Exception {
		expectError(mockMvc.perform(get(ENDPOINT, tenantId).principal(XIAOLIN)), HttpStatus.BAD_REQUEST,
				"INVALID_TENANT_ID", "租户 ID 必须是有效的正整数");
		verifyNoInteractions(tenantMemberMapper);
	}

	@ParameterizedTest
	@ValueSource(strings = {"101", "abc"})
	void requiresAuthenticationBeforeParsingTheTenantId(String tenantId) throws Exception {
		expectAuthenticationRequired(mockMvc.perform(get(ENDPOINT, tenantId)));
		verifyNoInteractions(tenantMemberMapper);
	}

	@Test
	void rejectsAnUnrecognizedPrincipalWithTheSameName() throws Exception {
		expectAuthenticationRequired(mockMvc.perform(get(ENDPOINT, 101).principal(XIAOLIN::getName)));
		verifyNoInteractions(tenantMemberMapper);
	}

	@Test
	void anonymousRequestCannotEstablishIdentityThroughAHeaderOrParameter() throws Exception {
		expectAuthenticationRequired(mockMvc.perform(get(ENDPOINT, 101)
				.header("X-User-Id", XIAOLIN_ID)
				.param("userId", Long.toString(XIAOLIN_ID))));
		verifyNoInteractions(tenantMemberMapper);
	}

	@Test
	void authenticatedRequestCannotOverrideItsPrincipalThroughAHeaderOrParameter() throws Exception {
		expectMembershipRequired(mockMvc.perform(get(ENDPOINT, 103).principal(XIAOLIN)
				.header("X-User-Id", 2002L)
				.param("userId", "3003")));
		verify(tenantMemberMapper).selectByTenantAndUser(103L, XIAOLIN_ID);
		verifyNoMoreInteractions(tenantMemberMapper);
	}

	private static void expectAuthenticationRequired(ResultActions response) throws Exception {
		expectError(response, HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "需要已认证的调用方身份");
	}

	private static void expectMembershipRequired(ResultActions response) throws Exception {
		expectError(response, HttpStatus.FORBIDDEN, "TENANT_MEMBERSHIP_REQUIRED", "无权访问目标租户");
	}

	private static void expectError(ResultActions response, HttpStatus statusCode, String code, String message)
			throws Exception {
		response.andExpect(status().is(statusCode.value()))
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("""
						{"code":"%s","message":"%s"}
						""".formatted(code, message), JsonCompareMode.STRICT));
	}
}
