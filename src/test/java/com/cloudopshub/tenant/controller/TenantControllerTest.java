package com.cloudopshub.tenant.controller;

import java.sql.SQLException;
import java.util.stream.Stream;

import com.cloudopshub.audit.entity.AuditEvent;
import com.cloudopshub.audit.service.AuditLogWriter;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.identity.security.ApiSecurityConfiguration;
import com.cloudopshub.identity.security.PasswordHashConfiguration;
import com.cloudopshub.identity.security.PlatformUserDetails;
import com.cloudopshub.tenant.entity.Tenant;
import com.cloudopshub.tenant.entity.TenantMember;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.mapper.TenantMapper;
import com.cloudopshub.tenant.mapper.TenantMemberMapper;
import com.cloudopshub.tenant.service.TenantMemberAlreadyExistsException;
import com.cloudopshub.tenant.service.TenantMemberService;
import com.cloudopshub.tenant.service.TenantService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TenantController.class)
@Import({TenantService.class, TenantMemberService.class, ApiSecurityConfiguration.class, PasswordHashConfiguration.class})
class TenantControllerTest {
	private static final String ENDPOINT = "/api/v1/tenants";
	private static final String VALID_INPUT = """
			{"code":"company-a","displayName":"甲公司"}
			""";
	private static final long CREATOR_ID = 1001L;
	private static final long TENANT_ID = 9007199254740993L;
	private static final PlatformUserDetails CREATOR = new PlatformUserDetails(CREATOR_ID, "xiaolin", "test-only");

	private final MockMvc mockMvc;

	@MockitoBean
	private TenantMapper tenantMapper;
	@MockitoBean
	private TenantMemberMapper tenantMemberMapper;
	@MockitoBean
	private UserDetailsService userDetailsService;
	@MockitoBean
	private PlatformUserService platformUserService;
	@MockitoBean
	private AuditLogWriter auditLogWriter;

	@Autowired
	TenantControllerTest(MockMvc mockMvc) {
		this.mockMvc = mockMvc;
	}

	@Test
	void returnsTheNormalizedTenantAndMakesTheTrustedCallerItsAdmin() throws Exception {
		stubTenantInsert();

		mockMvc.perform(authenticatedRequest("""
				{"code":"\u00a0 Company-A  ","displayName":"  甲公司 \u3000","userId":2002,"role":"MEMBER"}
				""").header("X-User-Id", 3003L).param("userId", "4004"))
				.andExpect(status().isCreated())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("""
						{"tenantId":"9007199254740993","code":"company-a","displayName":"甲公司"}
						""", JsonCompareMode.STRICT));

		var tenant = ArgumentCaptor.forClass(Tenant.class);
		verify(tenantMapper).insert(tenant.capture());
		assertThat(tenant.getValue().getCode()).isEqualTo("company-a");
		assertThat(tenant.getValue().getDisplayName()).isEqualTo("甲公司");
		var member = ArgumentCaptor.forClass(TenantMember.class);
		verify(tenantMemberMapper).insert(member.capture());
		assertThat(member.getValue().getTenantId()).isEqualTo(TENANT_ID);
		assertThat(member.getValue().getUserId()).isEqualTo(CREATOR_ID);
		assertThat(member.getValue().getRole()).isEqualTo(TenantRole.ADMIN);
		verify(auditLogWriter).append(AuditEvent.tenantCreated(TENANT_ID, CREATOR_ID));
	}

	@Test
	void acceptsMaximumFieldLengthsAfterTrimming() throws Exception {
		stubTenantInsert();
		String code = "a".repeat(64);
		String displayName = "😀".repeat(128);

		mockMvc.perform(authenticatedRequest("""
				{"code":" %s ","displayName":" %s "}
				""".formatted(code, displayName)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.code").value(code))
				.andExpect(jsonPath("$.displayName").value(displayName));
	}

	@ParameterizedTest
	@MethodSource("invalidInputs")
	void rejectsInvalidInputBeforeDatabaseCalls(String input) throws Exception {
		mockMvc.perform(authenticatedRequest(input))
				.andExpect(status().isBadRequest())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.code").value("INVALID_TENANT_INPUT"));
		verifyNoInteractions(tenantMapper, tenantMemberMapper);
	}

	private static Stream<String> invalidInputs() {
		return Stream.of(
				"",
				"{",
				"{}",
				"{\"code\":123,\"displayName\":\"甲公司\"}",
				"{\"code\":\"company-a\",\"displayName\":123}",
				"{\"code\":\" \u00a0 \" ,\"displayName\":\"甲公司\"}",
				"{\"code\":\"company-a\",\"displayName\":\" \u3000 \"}",
				"{\"code\":\"company_a\",\"displayName\":\"甲公司\"}",
				"{\"code\":\"company a\",\"displayName\":\"甲公司\"}",
				"{\"code\":\"company--a\",\"displayName\":\"甲公司\"}",
				"{\"code\":\"-company\",\"displayName\":\"甲公司\"}",
				"{\"code\":\"company-\",\"displayName\":\"甲公司\"}",
				"{\"code\":\"\u212a-company\",\"displayName\":\"甲公司\"}",
				"{\"code\":\"%s\",\"displayName\":\"甲公司\"}".formatted("a".repeat(65)),
				"{\"code\":\"company-a\",\"displayName\":\"%s\"}".formatted("😀".repeat(129)));
	}

	@Test
	void rejectsUnsupportedContentType() throws Exception {
		mockMvc.perform(post(ENDPOINT).with(user(CREATOR)).with(csrf().asHeader())
				.contentType(MediaType.TEXT_PLAIN).content(VALID_INPUT))
				.andExpect(status().isUnsupportedMediaType())
				.andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
		verifyNoInteractions(tenantMapper, tenantMemberMapper);
	}

	@Test
	void deniesAnonymousAndUntrustedCallersEvenWithCsrf() throws Exception {
		mockMvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(VALID_INPUT)
				.with(csrf().asHeader()).header("X-User-Id", CREATOR_ID))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
		mockMvc.perform(post(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content(VALID_INPUT)
				.with(user(CREATOR.getUsername())).with(csrf().asHeader()))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
		verifyNoInteractions(tenantMapper, tenantMemberMapper);
	}

	@Test
	void rejectsAnAuthenticatedRequestMissingCsrf() throws Exception {
		mockMvc.perform(post(ENDPOINT).with(user(CREATOR)).contentType(MediaType.APPLICATION_JSON).content(VALID_INPUT))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("CSRF_INVALID"));
		verifyNoInteractions(tenantMapper, tenantMemberMapper);
	}

	@ParameterizedTest
	@ValueSource(strings = {"uk_tenant_code", "tenant.uk_tenant_code"})
	void returnsConflictForTheTenantCodeConstraint(String key) throws Exception {
		when(tenantMapper.insert(any(Tenant.class))).thenThrow(duplicateKey(key));

		mockMvc.perform(authenticatedRequest(VALID_INPUT))
				.andExpect(status().isConflict())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.code").value("TENANT_CODE_CONFLICT"));
		verifyNoInteractions(tenantMemberMapper);
	}

	@Test
	void doesNotReportAnotherConstraintAsATenantCodeConflict() {
		DuplicateKeyException unexpected = duplicateKey("tenant.PRIMARY");
		when(tenantMapper.insert(any(Tenant.class))).thenThrow(unexpected);

		assertThatThrownBy(() -> mockMvc.perform(authenticatedRequest(VALID_INPUT))).hasCause(unexpected);
		verifyNoInteractions(tenantMemberMapper);
	}

	@Test
	void doesNotReportAMemberWriteFailureAsATenantCodeConflict() {
		stubTenantInsert();
		when(tenantMemberMapper.insert(any(TenantMember.class)))
				.thenThrow(duplicateKey("tenant_member.uk_tenant_member_tenant_user"));

		assertThatThrownBy(() -> mockMvc.perform(authenticatedRequest(VALID_INPUT)))
				.hasCauseInstanceOf(TenantMemberAlreadyExistsException.class);
	}

	private void stubTenantInsert() {
		when(tenantMapper.insert(any(Tenant.class))).thenAnswer(invocation -> {
			invocation.<Tenant>getArgument(0).setId(TENANT_ID);
			return 1;
		});
	}

	private static MockHttpServletRequestBuilder authenticatedRequest(String input) {
		return post(ENDPOINT).with(user(CREATOR)).with(csrf().asHeader())
				.contentType(MediaType.APPLICATION_JSON).content(input);
	}

	private static DuplicateKeyException duplicateKey(String key) {
		return new DuplicateKeyException("insert failed", new SQLException(
				"Duplicate entry 'test' for key '%s'".formatted(key), "23000", 1062));
	}
}
