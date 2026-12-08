package com.cloudopshub.tenant.controller;

import java.util.UUID;

import com.cloudopshub.identity.AuthTestRequests;
import com.cloudopshub.identity.mapper.PlatformUserCredentialMapper;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.tenant.entity.Tenant;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.mapper.TenantMapper;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfSystemProperty(named = "cloudops.mysql.integration", matches = "true")
@ActiveProfiles("mysql-it")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Transactional
class TenantMemberControllerIntegrationTest {

	private static final String ENDPOINT = "/api/v1/tenants/{tenantId}/members/me";

	private final MockMvc mockMvc;
	private final TenantMapper tenantMapper;
	private final PlatformUserService platformUserService;
	private final TenantMemberService tenantMemberService;
	private final PlatformUserCredentialMapper credentialMapper;
	private final PasswordEncoder passwordEncoder;

	@Autowired
	TenantMemberControllerIntegrationTest(MockMvc mockMvc, TenantMapper tenantMapper,
			PlatformUserService platformUserService, TenantMemberService tenantMemberService,
			PlatformUserCredentialMapper credentialMapper, PasswordEncoder passwordEncoder) {
		this.mockMvc = mockMvc;
		this.tenantMapper = tenantMapper;
		this.platformUserService = platformUserService;
		this.tenantMemberService = tenantMemberService;
		this.credentialMapper = credentialMapper;
		this.passwordEncoder = passwordEncoder;
	}

	@Test
	void readsTenantRolesFromMySqlAndRejectsUnauthorizedRequests() throws Exception {
		long companyA = createTenant("甲公司");
		long companyB = createTenant("乙公司");
		long companyC = createTenant("丙公司");
		String username = "my-role-" + UUID.randomUUID();
		String password = UUID.randomUUID().toString();
		long userId = platformUserService.createUser(username).getId();
		assertThat(credentialMapper.insert(userId, passwordEncoder.encode(password))).isEqualTo(1);
		tenantMemberService.addMember(companyA, userId, TenantRole.ADMIN);
		tenantMemberService.addMember(companyB, userId, TenantRole.MEMBER);

		var csrf = AuthTestRequests.fetchCsrf(mockMvc, null);
		MockHttpSession session = (MockHttpSession) mockMvc.perform(AuthTestRequests.loginRequest(csrf, username, password))
				.andExpect(status().isOk()).andExpect(jsonPath("$.userId").value(userId))
				.andReturn().getRequest().getSession(false);
		expectRole(session, companyA, TenantRole.ADMIN);
		expectRole(session, companyB, TenantRole.MEMBER);
		mockMvc.perform(get(ENDPOINT, companyC).session(session).header("X-User-Id", userId + 1)
				.param("userId", Long.toString(userId + 2)).param("role", "ADMIN"))
				.andExpect(status().isForbidden())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.code").value("TENANT_MEMBERSHIP_REQUIRED"));

		expectAuthenticationRequired(mockMvc.perform(get(ENDPOINT, companyA)));
		expectAuthenticationRequired(mockMvc.perform(get(ENDPOINT, companyA)
				.header("X-User-Id", Long.toString(userId))));
	}

	@Test
	void existingPlatformUserWithoutCredentialCannotLogin() throws Exception {
		String username = "no-credential-" + UUID.randomUUID();
		platformUserService.createUser(username);
		var csrf = AuthTestRequests.fetchCsrf(mockMvc, null);
		mockMvc.perform(AuthTestRequests.loginRequest(csrf, username, UUID.randomUUID().toString()))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
	}

	private void expectRole(MockHttpSession session, long tenantId, TenantRole role) throws Exception {
		mockMvc.perform(get(ENDPOINT, tenantId).session(session))
				.andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("""
						{"tenantId":%d,"role":"%s"}
						""".formatted(tenantId, role.name()), JsonCompareMode.STRICT));
	}

	private static void expectAuthenticationRequired(ResultActions response) throws Exception {
		response.andExpect(status().isUnauthorized())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
	}

	private long createTenant(String displayName) {
		Tenant tenant = new Tenant();
		tenant.setCode("test-" + UUID.randomUUID());
		tenant.setDisplayName(displayName);
		assertThat(tenantMapper.insert(tenant)).isEqualTo(1);
		return tenant.getId();
	}
}
