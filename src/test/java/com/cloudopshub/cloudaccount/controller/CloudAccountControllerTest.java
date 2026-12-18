package com.cloudopshub.cloudaccount.controller;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

import com.cloudopshub.audit.entity.AuditEvent;
import com.cloudopshub.audit.service.AuditLogWriter;
import com.cloudopshub.audit.service.AuditWriteException;
import com.cloudopshub.cloudaccount.entity.CloudAccount;
import com.cloudopshub.cloudaccount.mapper.CloudAccountMapper;
import com.cloudopshub.cloudaccount.service.CloudAccountService;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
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

@WebMvcTest(CloudAccountController.class)
@Import({CloudAccountService.class, TenantMemberService.class, ApiSecurityConfiguration.class, PasswordHashConfiguration.class})
class CloudAccountControllerTest {
	private static final String ENDPOINT = "/api/v1/tenants/{tenantId}/cloud-accounts";
	private static final String VALID_INPUT = """
			{"provider":"MOCK","externalAccountId":"Account-A","displayName":"模拟账号"}
			""";
	private static final long TENANT_ID = 9007199254740993L;
	private static final long CALLER_ID = 1001L;
	private static final PlatformUserDetails CALLER = new PlatformUserDetails(CALLER_ID, "xiaolin", "test-only");
	private final MockMvc mockMvc;

	@MockitoBean
	private CloudAccountMapper mapper;
	@MockitoBean
	private AuditLogWriter audit;
	@MockitoBean
	private TenantMemberMapper tenantMemberMapper;
	@MockitoBean
	private PlatformUserService platformUserService;
	@MockitoBean
	private UserDetailsService userDetailsService;

	@Autowired
	CloudAccountControllerTest(MockMvc mockMvc) {
		this.mockMvc = mockMvc;
	}

	@Test
	void adminRegistersAnHttpProviderAccount() throws Exception {
		stubRole(TenantRole.ADMIN);
		when(mapper.insert(any(CloudAccount.class))).thenAnswer(invocation -> {
			invocation.<CloudAccount>getArgument(0).setId(9007199254740992L);
			return 1;
		});

		mockMvc.perform(registration("""
				{"provider":"HTTP","externalAccountId":"acct-http-a","displayName":"HTTP 账号"}
				""").with(user(CALLER)).with(csrf().asHeader()))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.provider").value("HTTP"))
				.andExpect(jsonPath("$.externalAccountId").value("acct-http-a"));

		var account = ArgumentCaptor.forClass(CloudAccount.class);
		verify(mapper).insert(account.capture());
		assertThat(account.getValue().getProvider()).isEqualTo("HTTP");
		verify(audit).append(AuditEvent.cloudAccountRegistered(TENANT_ID, CALLER_ID, 9007199254740992L));
	}

	@Test
	void adminRegistersInThePathTenantWithExactStringIdsAndUtcTime() throws Exception {
		stubRole(TenantRole.ADMIN);
		when(mapper.insert(any(CloudAccount.class))).thenAnswer(invocation -> {
			invocation.<CloudAccount>getArgument(0).setId(9007199254740992L);
			return 1;
		});
		mockMvc.perform(registration("""
				{"provider":"MOCK","externalAccountId":"\u00a0 Account-A ","displayName":" 模拟账号 \u3000",
				 "tenantId":"42","userId":8080}
				""").with(user(CALLER)).with(csrf().asHeader()).header("X-User-Id", 999L))
				.andExpect(status().isCreated()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.tenantId").isString())
				.andExpect(jsonPath("$.cloudAccountId").isString())
				.andExpect(jsonPath("$.tenantId").value("9007199254740993"))
				.andExpect(jsonPath("$.cloudAccountId").value("9007199254740992"))
				.andExpect(jsonPath("$.provider").value("MOCK"))
				.andExpect(jsonPath("$.externalAccountId").value("Account-A"))
				.andExpect(jsonPath("$.displayName").value("模拟账号"))
				.andExpect(jsonPath("$.createdAt").value(org.hamcrest.Matchers.endsWith("Z")))
				.andExpect(jsonPath("$.updatedAt").doesNotExist());
		verify(tenantMemberMapper).selectByTenantAndUser(TENANT_ID, CALLER_ID);
		var account = ArgumentCaptor.forClass(CloudAccount.class);
		verify(mapper).insert(account.capture());
		assertThat(account.getValue().getTenantId()).isEqualTo(TENANT_ID);
		assertThat(account.getValue().getCreatedAt()).isEqualTo(account.getValue().getUpdatedAt());
		verify(audit).append(AuditEvent.cloudAccountRegistered(TENANT_ID, CALLER_ID, 9007199254740992L));
	}

	@Test
	void memberCanReadButCannotRegister() throws Exception {
		stubRole(TenantRole.MEMBER);
		expectError(mockMvc.perform(registration(VALID_INPUT).with(user(CALLER)).with(csrf())),
				HttpStatus.FORBIDDEN, "TENANT_ADMIN_REQUIRED");
		verifyNoInteractions(mapper);
		when(mapper.selectTenantPage(TENANT_ID, null, 21)).thenReturn(List.of());
		mockMvc.perform(get(ENDPOINT, TENANT_ID).with(user(CALLER)))
				.andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("{\"items\":[],\"nextCursor\":null}", JsonCompareMode.STRICT));
		verify(mapper).selectTenantPage(TENANT_ID, null, 21);
	}

	@Test
	void bothOperationsRejectAnAuthenticatedCallerOutsideTheTenant() throws Exception {
		expectError(mockMvc.perform(get(ENDPOINT, TENANT_ID).with(user(CALLER))), HttpStatus.FORBIDDEN,
				"TENANT_MEMBERSHIP_REQUIRED");
		expectError(mockMvc.perform(registration(VALID_INPUT).with(user(CALLER)).with(csrf())), HttpStatus.FORBIDDEN,
				"TENANT_ADMIN_REQUIRED");
		verifyNoInteractions(mapper);
	}

	@Test
	void csrfAndAuthenticationErrorsAreDistinct() throws Exception {
		expectError(mockMvc.perform(get(ENDPOINT, TENANT_ID)), HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED");
		expectError(mockMvc.perform(registration(VALID_INPUT).with(csrf().asHeader())), HttpStatus.UNAUTHORIZED,
				"AUTHENTICATION_REQUIRED");
		expectError(mockMvc.perform(registration(VALID_INPUT).with(user(CALLER))), HttpStatus.FORBIDDEN, "CSRF_INVALID");
		verifyNoInteractions(mapper, tenantMemberMapper);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "{", "{}", "{\"provider\":\"AWS\",\"externalAccountId\":\"a\",\"displayName\":\"b\"}",
			"{\"provider\":\"mock\",\"externalAccountId\":\"a\",\"displayName\":\"b\"}",
			"{\"provider\":\"MOCK\",\"externalAccountId\":1,\"displayName\":\"b\"}",
			"{\"provider\":\"MOCK\",\"externalAccountId\":\"甲\",\"displayName\":\"b\"}",
			"{\"provider\":\"MOCK\",\"externalAccountId\":\"a\",\"displayName\":\"\u3000\"}"})
	void rejectsInvalidRegistration(String input) throws Exception {
		expectError(mockMvc.perform(registration(input).with(user(CALLER)).with(csrf())), HttpStatus.BAD_REQUEST,
				"INVALID_CLOUD_ACCOUNT_INPUT");
		verifyNoInteractions(mapper, tenantMemberMapper);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "001", "9223372036854775808", "abc"})
	void rejectsInvalidTenantIds(String tenantId) throws Exception {
		expectError(mockMvc.perform(get(ENDPOINT, tenantId).with(user(CALLER))), HttpStatus.BAD_REQUEST, "INVALID_TENANT_ID");
		expectError(mockMvc.perform(post(ENDPOINT, tenantId).with(user(CALLER)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(VALID_INPUT)), HttpStatus.BAD_REQUEST, "INVALID_TENANT_ID");
		verifyNoInteractions(mapper, tenantMemberMapper);
	}

	@ParameterizedTest
	@CsvSource({"limit,0", "limit,101", "limit,99999999999", "limit,1.5", "limit,''", "beforeId,001", "beforeId,0",
			"beforeId,-1", "beforeId,9223372036854775808", "beforeId,''"})
	void rejectsInvalidPagination(String parameter, String value) throws Exception {
		expectError(mockMvc.perform(get(ENDPOINT, TENANT_ID).param(parameter, value).with(user(CALLER))),
				HttpStatus.BAD_REQUEST, "INVALID_QUERY_PARAMETERS");
		verifyNoInteractions(mapper, tenantMemberMapper);
	}

	@Test
	void paginationUsesTheLastVisibleIdAndANullCursorForAnExactlyFullFinalPage() throws Exception {
		stubRole(TenantRole.MEMBER);
		long firstId = 9007199254740993L;
		long secondId = 9007199254740992L;
		CloudAccount first = account(firstId);
		CloudAccount second = account(secondId);
		when(mapper.selectTenantPage(TENANT_ID, null, 2)).thenReturn(List.of(first, second));
		when(mapper.selectTenantPage(TENANT_ID, firstId, 2)).thenReturn(List.of(second));
		mockMvc.perform(get(ENDPOINT, TENANT_ID).param("limit", "1").with(user(CALLER)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.nextCursor").isString())
				.andExpect(jsonPath("$.items[0].cloudAccountId").value("9007199254740993"))
				.andExpect(jsonPath("$.nextCursor").value("9007199254740993"));
		mockMvc.perform(get(ENDPOINT, TENANT_ID).param("limit", "1").param("beforeId", Long.toString(firstId)).with(user(CALLER)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].cloudAccountId").value("9007199254740992"))
				.andExpect(jsonPath("$.nextCursor").value(org.hamcrest.Matchers.nullValue()));
	}

	@Test
	void acceptsMaximumLimitAndPositiveLongCursor() throws Exception {
		stubRole(TenantRole.MEMBER);
		when(mapper.selectTenantPage(TENANT_ID, Long.MAX_VALUE, 101)).thenReturn(List.of());
		mockMvc.perform(get(ENDPOINT, TENANT_ID).param("limit", "100").param("beforeId", Long.toString(Long.MAX_VALUE))
				.with(user(CALLER))).andExpect(status().isOk());
		verify(mapper).selectTenantPage(TENANT_ID, Long.MAX_VALUE, 101);
	}

	@Test
	void onlyTheAccountBusinessKeyIsAnAccountConflict() throws Exception {
		stubRole(TenantRole.ADMIN);
		var otherKey = duplicateKey("cloud_account.uk_cloud_account_tenant_id");
		when(mapper.insert(any(CloudAccount.class)))
				.thenThrow(duplicateKey("cloud_account.uk_cloud_account_tenant_provider_external"), otherKey);
		expectError(mockMvc.perform(registration(VALID_INPUT).with(user(CALLER)).with(csrf())), HttpStatus.CONFLICT,
				"CLOUD_ACCOUNT_ALREADY_EXISTS");
		assertThatThrownBy(() -> mockMvc.perform(registration(VALID_INPUT).with(user(CALLER)).with(csrf())))
				.hasCause(otherKey);
		verifyNoInteractions(audit);
	}

	@Test
	void auditFailureIsReportedWithoutExposingTheCauseOrReturningConflict() throws Exception {
		stubRole(TenantRole.ADMIN);
		when(mapper.insert(any(CloudAccount.class))).thenAnswer(invocation -> {
			invocation.<CloudAccount>getArgument(0).setId(55L);
			return 1;
		});
		doThrow(new AuditWriteException(duplicateKey("audit_log.uk_audit_log_event")))
				.when(audit).append(AuditEvent.cloudAccountRegistered(TENANT_ID, CALLER_ID, 55L));

		mockMvc.perform(registration(VALID_INPUT).with(user(CALLER)).with(csrf()))
				.andExpect(status().isInternalServerError()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("""
						{"code":"AUDIT_WRITE_FAILED","message":"操作暂时无法完成"}
						""", JsonCompareMode.STRICT));
	}

	private void stubRole(TenantRole role) {
		TenantMember member = new TenantMember();
		member.setRole(role);
		when(tenantMemberMapper.selectByTenantAndUser(TENANT_ID, CALLER_ID)).thenReturn(member);
	}

	private static CloudAccount account(long id) {
		CloudAccount account = new CloudAccount();
		account.setId(id);
		account.setTenantId(TENANT_ID);
		account.setProvider("MOCK");
		account.setExternalAccountId("Account-" + id);
		account.setDisplayName("模拟账号");
		account.setCreatedAt(LocalDateTime.parse("2026-12-10T01:02:03.123456"));
		return account;
	}

	private static MockHttpServletRequestBuilder registration(String body) {
		return post(ENDPOINT, TENANT_ID).contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private static void expectError(ResultActions response, HttpStatus expected, String code) throws Exception {
		response.andExpect(status().is(expected.value())).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.code").value(code)).andExpect(jsonPath("$.message").isString());
	}

	private static DuplicateKeyException duplicateKey(String key) {
		return new DuplicateKeyException("insert failed", new SQLException(
				"Duplicate entry 'Account-A' for key '%s'".formatted(key), "23000", 1062));
	}
}
