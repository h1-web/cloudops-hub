package com.cloudopshub.tenant.controller;

import java.util.List;

import com.cloudopshub.audit.entity.AuditEvent;
import com.cloudopshub.audit.service.AuditLogWriter;
import com.cloudopshub.identity.entity.PlatformUser;
import com.cloudopshub.identity.mapper.PlatformUserMapper;
import com.cloudopshub.identity.security.ApiSecurityConfiguration;
import com.cloudopshub.identity.security.PasswordHashConfiguration;
import com.cloudopshub.identity.security.PlatformUserDetails;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.tenant.entity.Tenant;
import com.cloudopshub.tenant.entity.TenantMember;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.mapper.TenantMemberMapper;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TenantMemberController.class)
@Import({TenantMemberService.class, PlatformUserService.class, ApiSecurityConfiguration.class, PasswordHashConfiguration.class})
class TenantMemberControllerTest {

	private static final String ENDPOINT = "/api/v1/tenants/{tenantId}/members/me";
	private static final String MY_TENANTS = "/api/v1/auth/me/tenants";
	private static final String MEMBERS = "/api/v1/tenants/{tenantId}/members";
	private static final String NEW_MEMBER = "{\"username\":\"xiaomei\"}";
	private static final long XIAOLIN_ID = 1001L;
	private static final PlatformUserDetails XIAOLIN = new PlatformUserDetails(XIAOLIN_ID, "xiaolin", "test-only");

	private final MockMvc mockMvc;

	@MockitoBean
	private TenantMemberMapper tenantMemberMapper;
	@MockitoBean
	private PlatformUserMapper platformUserMapper;

	@MockitoBean
	private UserDetailsService userDetailsService;
	@MockitoBean
	private AuditLogWriter auditLogWriter;

	@Autowired
	TenantMemberControllerTest(MockMvc mockMvc) {
		this.mockMvc = mockMvc;
	}

	@ParameterizedTest
	@CsvSource({"101,ADMIN", "102,MEMBER", "9007199254740992,ADMIN", "9007199254740993,MEMBER"})
	void returnsTheCallersRoleInTheRequestedTenant(long tenantId, TenantRole role) throws Exception {
		TenantMember member = new TenantMember();
		member.setTenantId(tenantId);
		member.setUserId(XIAOLIN_ID);
		member.setRole(role);
		when(tenantMemberMapper.selectByTenantAndUser(tenantId, XIAOLIN_ID)).thenReturn(member);

		mockMvc.perform(get(ENDPOINT, tenantId).with(user(XIAOLIN)))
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
		expectMembershipRequired(mockMvc.perform(get(ENDPOINT, tenantId).with(user(XIAOLIN))));
		verify(tenantMemberMapper).selectByTenantAndUser(tenantId, XIAOLIN_ID);
		verifyNoMoreInteractions(tenantMemberMapper);
	}

	@ParameterizedTest
	@ValueSource(strings = {"abc", "0", "-1", "9223372036854775808", "007"})
	void rejectsInvalidTenantIdForAuthenticatedCaller(String tenantId) throws Exception {
		expectError(mockMvc.perform(get(ENDPOINT, tenantId).with(user(XIAOLIN))), HttpStatus.BAD_REQUEST,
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
		expectAuthenticationRequired(mockMvc.perform(get(ENDPOINT, 101).with(user(XIAOLIN.getUsername()))));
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
		expectMembershipRequired(mockMvc.perform(get(ENDPOINT, 103).with(user(XIAOLIN))
				.header("X-User-Id", 2002L)
				.param("userId", "3003")));
		verify(tenantMemberMapper).selectByTenantAndUser(103L, XIAOLIN_ID);
		verifyNoMoreInteractions(tenantMemberMapper);
	}

	@Test
	void returnsOnlyTheCallersTenantsWithDistinctStringIds() throws Exception {
		when(tenantMemberMapper.selectTenantsByUser(XIAOLIN_ID)).thenReturn(List.of(
				tenant(9007199254740992L, "company-a", "甲公司"),
				tenant(9007199254740993L, "company-b", "乙公司")));

		mockMvc.perform(get(MY_TENANTS).with(user(XIAOLIN))
				.header("X-User-Id", 2002L).param("userId", "3003"))
				.andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("""
						{"items":[
						  {"tenantId":"9007199254740992","code":"company-a","displayName":"甲公司"},
						  {"tenantId":"9007199254740993","code":"company-b","displayName":"乙公司"}
						]}
						""", JsonCompareMode.STRICT));
		verify(tenantMemberMapper).selectTenantsByUser(XIAOLIN_ID);
		verifyNoMoreInteractions(tenantMemberMapper);
	}

	@Test
	void returnsAnEmptyTenantListForAnAuthenticatedUserWithoutMembership() throws Exception {
		when(tenantMemberMapper.selectTenantsByUser(XIAOLIN_ID)).thenReturn(List.of());

		mockMvc.perform(get(MY_TENANTS).with(user(XIAOLIN)))
				.andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("""
						{"items":[]}
						""", JsonCompareMode.STRICT));
		verify(tenantMemberMapper).selectTenantsByUser(XIAOLIN_ID);
		verifyNoMoreInteractions(tenantMemberMapper);
	}

	@Test
	void refusesTenantListingWithoutATrustedPrincipal() throws Exception {
		expectAuthenticationRequired(mockMvc.perform(get(MY_TENANTS)));
		expectAuthenticationRequired(mockMvc.perform(get(MY_TENANTS)
				.header("X-User-Id", XIAOLIN_ID).param("userId", Long.toString(XIAOLIN_ID))));
		expectAuthenticationRequired(mockMvc.perform(get(MY_TENANTS).with(user(XIAOLIN.getUsername()))));
		verifyNoInteractions(tenantMemberMapper);
	}

	@Test
	void adminAddsAnExistingUserByNormalizedUsernameWithFixedMemberRole() throws Exception {
		long tenantId = 9007199254740993L;
		stubCallerRole(tenantId, TenantRole.ADMIN);
		stubPlatformUser(2002L, "xiaomei");
		when(tenantMemberMapper.insert(any(TenantMember.class))).thenAnswer(invocation -> {
			invocation.<TenantMember>getArgument(0).setId(3003L);
			return 1;
		});
		mockMvc.perform(addMemberRequest(tenantId, """
				{"username":"\u00a0 XIAOMEI \u3000","userId":3003,"role":"ADMIN"}
				""").with(user(XIAOLIN)).with(csrf().asHeader()).header("X-User-Id", 4004L))
				.andExpect(status().isCreated())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("""
						{"tenantId":"9007199254740993","username":"xiaomei","role":"MEMBER"}
						""", JsonCompareMode.STRICT));

		var order = inOrder(tenantMemberMapper, platformUserMapper);
		var member = ArgumentCaptor.forClass(TenantMember.class);
		order.verify(tenantMemberMapper).selectByTenantAndUser(tenantId, XIAOLIN_ID);
		order.verify(platformUserMapper).selectByUsername("xiaomei");
		order.verify(tenantMemberMapper).insert(member.capture());
		assertThat(member.getValue().getTenantId()).isEqualTo(tenantId);
		assertThat(member.getValue().getUserId()).isEqualTo(2002L);
		assertThat(member.getValue().getRole()).isEqualTo(TenantRole.MEMBER);
		verify(auditLogWriter).append(AuditEvent.tenantMemberAdded(tenantId, XIAOLIN_ID, 3003L));
	}

	@Test
	void memberCannotLookUpOrAddAUser() throws Exception {
		stubCallerRole(101L, TenantRole.MEMBER);
		expectAdminRequired(mockMvc.perform(addMemberRequest(101L, NEW_MEMBER).with(user(XIAOLIN)).with(csrf())));
		verify(tenantMemberMapper).selectByTenantAndUser(101L, XIAOLIN_ID);
		verifyNoMoreInteractions(tenantMemberMapper);
		verifyNoInteractions(platformUserMapper);
	}

	@Test
	void adminOfOneCompanyCannotAddToAnotherCompany() throws Exception {
		stubCallerRole(101L, TenantRole.ADMIN);
		expectAdminRequired(mockMvc.perform(addMemberRequest(102L, NEW_MEMBER).with(user(XIAOLIN)).with(csrf())));
		verify(tenantMemberMapper).selectByTenantAndUser(102L, XIAOLIN_ID);
		verifyNoMoreInteractions(tenantMemberMapper);
		verifyNoInteractions(platformUserMapper);
	}

	@Test
	void adminReceivesNotFoundForAnUnknownUsername() throws Exception {
		stubCallerRole(101L, TenantRole.ADMIN);
		expectError(mockMvc.perform(addMemberRequest(101L, NEW_MEMBER).with(user(XIAOLIN)).with(csrf())),
				HttpStatus.NOT_FOUND, "PLATFORM_USER_NOT_FOUND", "目标用户不存在");
		verify(platformUserMapper).selectByUsername("xiaomei");
		verify(tenantMemberMapper).selectByTenantAndUser(101L, XIAOLIN_ID);
		verifyNoMoreInteractions(tenantMemberMapper);
	}

	@Test
	void addingAnExistingAdminReturnsConflictWithoutUpdatingMembership() throws Exception {
		stubCallerRole(101L, TenantRole.ADMIN);
		stubPlatformUser(XIAOLIN_ID, "xiaolin");
		when(tenantMemberMapper.insert(any(TenantMember.class))).thenThrow(new DuplicateKeyException("duplicate"));
		expectError(mockMvc.perform(addMemberRequest(101L, "{\"username\":\"xiaolin\"}")
				.with(user(XIAOLIN)).with(csrf())), HttpStatus.CONFLICT, "TENANT_MEMBER_ALREADY_EXISTS", "该用户已经是企业成员");
		verify(tenantMemberMapper).selectByTenantAndUser(101L, XIAOLIN_ID);
		verify(tenantMemberMapper).insert(any(TenantMember.class));
		verifyNoMoreInteractions(tenantMemberMapper);
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{\"username\":123}", "{\"username\":\" \u00a0 \"}", "{"})
	void rejectsInvalidUsernameInput(String input) throws Exception {
		expectError(mockMvc.perform(addMemberRequest(101L, input).with(user(XIAOLIN)).with(csrf())),
				HttpStatus.BAD_REQUEST, "INVALID_TENANT_MEMBER_INPUT", "请提供有效的用户名");
		verifyNoInteractions(tenantMemberMapper, platformUserMapper);
	}

	@Test
	void rejectsInvalidTenantIdForAnAddition() throws Exception {
		expectError(mockMvc.perform(addMemberRequest("9223372036854775808", NEW_MEMBER).with(user(XIAOLIN)).with(csrf())),
				HttpStatus.BAD_REQUEST, "INVALID_TENANT_ID", "租户 ID 必须是有效的正整数");
		verifyNoInteractions(tenantMemberMapper, platformUserMapper);
	}

	@Test
	void csrfAndAuthenticationFailuresUseDifferentErrors() throws Exception {
		expectAuthenticationRequired(mockMvc.perform(addMemberRequest(101L, NEW_MEMBER).with(csrf().asHeader())));
		expectError(mockMvc.perform(addMemberRequest(101L, NEW_MEMBER).with(user(XIAOLIN))),
				HttpStatus.FORBIDDEN, "CSRF_INVALID", "CSRF Token 缺失或无效");
		verifyNoInteractions(tenantMemberMapper, platformUserMapper);
	}

	@Test
	void adminChangesRoleAndReturnsTheStoredRole() throws Exception {
		long tenantId = 101L;
		long userId = 2002L;
		stubCallerRoleForUpdate(tenantId, TenantRole.ADMIN);
		stubTargetMemberForUpdate(tenantId, userId, TenantRole.MEMBER);
		when(tenantMemberMapper.updateRole(tenantId, userId, TenantRole.ADMIN)).thenReturn(1);

		mockMvc.perform(changeRoleRequest(tenantId, userId, "{\"role\":\"ADMIN\"}")
				.with(user(XIAOLIN)).with(csrf().asHeader()))
				.andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("""
						{"tenantId":"101","userId":"2002","role":"ADMIN"}
						""", JsonCompareMode.STRICT));

		verify(tenantMemberMapper).selectByTenantAndUserForUpdate(tenantId, XIAOLIN_ID);
		verify(tenantMemberMapper).selectByTenantAndUserForUpdate(tenantId, userId);
		verify(tenantMemberMapper).updateRole(tenantId, userId, TenantRole.ADMIN);
	}

	@Test
	void demotingOneAdminAmongTwoReturnsTheStoredRole() throws Exception {
		long tenantId = 101L;
		long targetId = 2002L;
		stubCallerRoleForUpdate(tenantId, TenantRole.ADMIN);
		stubTargetMemberForUpdate(tenantId, targetId, TenantRole.ADMIN);
		when(tenantMemberMapper.countOtherAdmins(tenantId, targetId)).thenReturn(1L);
		when(tenantMemberMapper.updateRole(tenantId, targetId, TenantRole.MEMBER)).thenReturn(1);

		mockMvc.perform(changeRoleRequest(tenantId, targetId, "{\"role\":\"MEMBER\"}")
				.with(user(XIAOLIN)).with(csrf().asHeader()))
				.andExpect(status().isOk())
				.andExpect(content().json("""
						{"tenantId":"101","userId":"2002","role":"MEMBER"}
						""", JsonCompareMode.STRICT));

		verify(tenantMemberMapper).countOtherAdmins(tenantId, targetId);
		verify(tenantMemberMapper).updateRole(tenantId, targetId, TenantRole.MEMBER);
	}

	@Test
	void demotingTheLastAdminIsRejectedWithoutWriting() throws Exception {
		long tenantId = 101L;
		long targetId = 2002L;
		stubCallerRoleForUpdate(tenantId, TenantRole.ADMIN);
		stubTargetMemberForUpdate(tenantId, targetId, TenantRole.ADMIN);
		when(tenantMemberMapper.countOtherAdmins(tenantId, targetId)).thenReturn(0L);

		expectError(mockMvc.perform(changeRoleRequest(tenantId, targetId, "{\"role\":\"MEMBER\"}")
				.with(user(XIAOLIN)).with(csrf().asHeader())),
				HttpStatus.CONFLICT, "TENANT_LAST_ADMIN_REQUIRED", "企业至少需要保留一名管理员");

		verify(tenantMemberMapper).selectByTenantAndUserForUpdate(tenantId, XIAOLIN_ID);
		verify(tenantMemberMapper).selectByTenantAndUserForUpdate(tenantId, targetId);
		verify(tenantMemberMapper).countOtherAdmins(tenantId, targetId);
		verify(tenantMemberMapper, org.mockito.Mockito.never()).updateRole(any(Long.class), any(Long.class), any());
	}

	@Test
	void changingTheRoleOfAMissingOrForeignMemberReturnsNotFound() throws Exception {
		long tenantId = 101L;
		long missingId = 5005L;
		stubCallerRoleForUpdate(tenantId, TenantRole.ADMIN);
		when(tenantMemberMapper.selectByTenantAndUserForUpdate(tenantId, missingId)).thenReturn(null);

		expectError(mockMvc.perform(changeRoleRequest(tenantId, missingId, "{\"role\":\"MEMBER\"}")
				.with(user(XIAOLIN)).with(csrf().asHeader())),
				HttpStatus.NOT_FOUND, "TENANT_MEMBER_NOT_FOUND", "企业成员不存在");
		verify(tenantMemberMapper, org.mockito.Mockito.never()).updateRole(any(Long.class), any(Long.class), any());
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{\"role\":123}", "{\"role\":\"OWNER\"}", "{"})
	void rejectsInvalidRoleInputWithoutDatabaseWrites(String input) throws Exception {
		expectError(mockMvc.perform(changeRoleRequest(101L, 2002L, input).with(user(XIAOLIN)).with(csrf().asHeader())),
				HttpStatus.BAD_REQUEST, "INVALID_TENANT_MEMBER_INPUT", "请提供有效的成员角色");
		verifyNoInteractions(tenantMemberMapper);
	}

	@Test
	void changingRoleRequiresTenantAdminAndRejectsMemberAndOtherTenant() throws Exception {
		long tenantId = 101L;
		long targetId = 2002L;
		stubCallerRoleForUpdate(tenantId, TenantRole.MEMBER);
		expectAdminRequired(mockMvc.perform(changeRoleRequest(tenantId, targetId, "{\"role\":\"MEMBER\"}")
				.with(user(XIAOLIN)).with(csrf().asHeader())));
		verify(tenantMemberMapper).selectByTenantAndUserForUpdate(tenantId, XIAOLIN_ID);

		org.mockito.Mockito.clearInvocations(tenantMemberMapper);
		stubCallerRoleForUpdate(tenantId, TenantRole.ADMIN);
		when(tenantMemberMapper.selectByTenantAndUserForUpdate(tenantId, targetId)).thenReturn(null);
		expectError(mockMvc.perform(changeRoleRequest(tenantId, targetId, "{\"role\":\"MEMBER\"}")
				.with(user(XIAOLIN)).with(csrf().asHeader())),
				HttpStatus.NOT_FOUND, "TENANT_MEMBER_NOT_FOUND", "企业成员不存在");
	}

	@Test
	void changingRoleRequiresAuthenticationAndCsrfAndValidIds() throws Exception {
		expectAuthenticationRequired(mockMvc.perform(changeRoleRequest(101L, 2002L, "{\"role\":\"MEMBER\"}")
				.with(csrf().asHeader())));
		expectError(mockMvc.perform(changeRoleRequest(101L, 2002L, "{\"role\":\"MEMBER\"}").with(user(XIAOLIN))),
				HttpStatus.FORBIDDEN, "CSRF_INVALID", "CSRF Token 缺失或无效");
		expectError(mockMvc.perform(changeRoleRequest("abc", 2002L, "{\"role\":\"MEMBER\"}")
				.with(user(XIAOLIN)).with(csrf().asHeader())),
				HttpStatus.BAD_REQUEST, "INVALID_TENANT_ID", "租户 ID 必须是有效的正整数");
		expectError(mockMvc.perform(changeRoleRequest(101L, "007", "{\"role\":\"MEMBER\"}")
				.with(user(XIAOLIN)).with(csrf().asHeader())),
				HttpStatus.BAD_REQUEST, "INVALID_TENANT_MEMBER_ID", "成员用户 ID 必须是有效的正整数");
		verifyNoInteractions(tenantMemberMapper);
	}

	@Test
	void adminRemovesAMemberAndReturnsNoContent() throws Exception {
		long tenantId = 101L;
		long targetId = 2002L;
		stubCallerRoleForUpdate(tenantId, TenantRole.ADMIN);
		stubTargetMemberForUpdate(tenantId, targetId, TenantRole.MEMBER);
		when(tenantMemberMapper.deleteByTenantAndUser(tenantId, targetId)).thenReturn(1);

		mockMvc.perform(removeMemberRequest(tenantId, targetId).with(user(XIAOLIN)).with(csrf().asHeader()))
				.andExpect(status().isNoContent())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

		verify(tenantMemberMapper).selectByTenantAndUserForUpdate(tenantId, XIAOLIN_ID);
		verify(tenantMemberMapper).selectByTenantAndUserForUpdate(tenantId, targetId);
		verify(tenantMemberMapper).deleteByTenantAndUser(tenantId, targetId);
	}

	@Test
	void removingTheLastAdminIsRejectedWithoutWriting() throws Exception {
		long tenantId = 101L;
		long targetId = 2002L;
		stubCallerRoleForUpdate(tenantId, TenantRole.ADMIN);
		stubTargetMemberForUpdate(tenantId, targetId, TenantRole.ADMIN);
		when(tenantMemberMapper.countOtherAdmins(tenantId, targetId)).thenReturn(0L);

		expectError(mockMvc.perform(removeMemberRequest(tenantId, targetId).with(user(XIAOLIN)).with(csrf().asHeader())),
				HttpStatus.CONFLICT, "TENANT_LAST_ADMIN_REQUIRED", "企业至少需要保留一名管理员");
		verify(tenantMemberMapper, org.mockito.Mockito.never()).deleteByTenantAndUser(any(Long.class), any(Long.class));
	}

	@Test
	void removingAMissingOrForeignMemberReturnsNotFound() throws Exception {
		long tenantId = 101L;
		long missingId = 5005L;
		stubCallerRoleForUpdate(tenantId, TenantRole.ADMIN);
		when(tenantMemberMapper.selectByTenantAndUserForUpdate(tenantId, missingId)).thenReturn(null);

		expectError(mockMvc.perform(removeMemberRequest(tenantId, missingId).with(user(XIAOLIN)).with(csrf().asHeader())),
				HttpStatus.NOT_FOUND, "TENANT_MEMBER_NOT_FOUND", "企业成员不存在");
		verify(tenantMemberMapper, org.mockito.Mockito.never()).deleteByTenantAndUser(any(Long.class), any(Long.class));
	}

	@Test
	void removingAMemberRequiresTenantAdmin() throws Exception {
		long tenantId = 101L;
		stubCallerRoleForUpdate(tenantId, TenantRole.MEMBER);
		expectAdminRequired(mockMvc.perform(removeMemberRequest(tenantId, 2002L).with(user(XIAOLIN)).with(csrf().asHeader())));
		verify(tenantMemberMapper).selectByTenantAndUserForUpdate(tenantId, XIAOLIN_ID);
	}

	private void stubCallerRole(long tenantId, TenantRole role) {
		TenantMember member = new TenantMember();
		member.setRole(role);
		when(tenantMemberMapper.selectByTenantAndUser(tenantId, XIAOLIN_ID)).thenReturn(member);
	}

	private void stubCallerRoleForUpdate(long tenantId, TenantRole role) {
		TenantMember member = new TenantMember();
		member.setTenantId(tenantId);
		member.setUserId(XIAOLIN_ID);
		member.setRole(role);
		when(tenantMemberMapper.selectByTenantAndUserForUpdate(tenantId, XIAOLIN_ID)).thenReturn(member);
	}

	private void stubTargetMemberForUpdate(long tenantId, long userId, TenantRole role) {
		TenantMember member = new TenantMember();
		member.setId(3003L);
		member.setTenantId(tenantId);
		member.setUserId(userId);
		member.setRole(role);
		when(tenantMemberMapper.selectByTenantAndUserForUpdate(tenantId, userId)).thenReturn(member);
	}

	private static MockHttpServletRequestBuilder changeRoleRequest(Object tenantId, Object userId, String input) {
		return put("/api/v1/tenants/{tenantId}/members/{userId}", tenantId, userId)
				.contentType(MediaType.APPLICATION_JSON).content(input);
	}

	private static MockHttpServletRequestBuilder removeMemberRequest(Object tenantId, Object userId) {
		return delete("/api/v1/tenants/{tenantId}/members/{userId}", tenantId, userId);
	}

	private void stubPlatformUser(long userId, String username) {
		PlatformUser target = new PlatformUser();
		target.setId(userId);
		target.setUsername(username);
		when(platformUserMapper.selectByUsername(username)).thenReturn(target);
	}

	private static MockHttpServletRequestBuilder addMemberRequest(Object tenantId, String input) {
		return post(MEMBERS, tenantId).contentType(MediaType.APPLICATION_JSON).content(input);
	}

	private static void expectAdminRequired(ResultActions response) throws Exception {
		expectError(response, HttpStatus.FORBIDDEN, "TENANT_ADMIN_REQUIRED", "需要目标企业的管理员权限");
	}

	private static Tenant tenant(long id, String code, String displayName) {
		Tenant tenant = new Tenant();
		tenant.setId(id);
		tenant.setCode(code);
		tenant.setDisplayName(displayName);
		return tenant;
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
