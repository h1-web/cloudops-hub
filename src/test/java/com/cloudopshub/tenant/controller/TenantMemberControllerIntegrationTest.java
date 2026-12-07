package com.cloudopshub.tenant.controller;

import java.util.UUID;

import com.cloudopshub.identity.security.PlatformUserPrincipal;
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

	@Autowired
	TenantMemberControllerIntegrationTest(MockMvc mockMvc, TenantMapper tenantMapper,
			PlatformUserService platformUserService, TenantMemberService tenantMemberService) {
		this.mockMvc = mockMvc;
		this.tenantMapper = tenantMapper;
		this.platformUserService = platformUserService;
		this.tenantMemberService = tenantMemberService;
	}

	@Test
	void readsTenantRolesFromMySqlAndRejectsUnauthorizedRequests() throws Exception {
		long companyA = createTenant("甲公司");
		long companyB = createTenant("乙公司");
		long companyC = createTenant("丙公司");
		long userId = platformUserService.createUser("my-role-" + UUID.randomUUID()).getId();
		PlatformUserPrincipal caller = new PlatformUserPrincipal(userId);
		tenantMemberService.addMember(companyA, userId, TenantRole.ADMIN);
		tenantMemberService.addMember(companyB, userId, TenantRole.MEMBER);

		expectRole(caller, companyA, TenantRole.ADMIN);
		expectRole(caller, companyB, TenantRole.MEMBER);
		mockMvc.perform(get(ENDPOINT, companyC).principal(caller))
				.andExpect(status().isForbidden())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.code").value("TENANT_MEMBERSHIP_REQUIRED"));

		expectAuthenticationRequired(mockMvc.perform(get(ENDPOINT, companyA)));
		expectAuthenticationRequired(mockMvc.perform(get(ENDPOINT, companyA)
				.header("X-User-Id", Long.toString(userId))));
	}

	private void expectRole(PlatformUserPrincipal caller, long tenantId, TenantRole role) throws Exception {
		mockMvc.perform(get(ENDPOINT, tenantId).principal(caller))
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
