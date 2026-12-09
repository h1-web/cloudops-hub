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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
	private static final String MY_TENANTS = "/api/v1/auth/me/tenants";

	private final MockMvc mockMvc;
	private final TenantMapper tenantMapper;
	private final PlatformUserService platformUserService;
	private final TenantMemberService tenantMemberService;
	private final PlatformUserCredentialMapper credentialMapper;
	private final PasswordEncoder passwordEncoder;
	private final JdbcTemplate jdbc;
	private final TransactionTemplate transactions;

	@Autowired
	TenantMemberControllerIntegrationTest(MockMvc mockMvc, TenantMapper tenantMapper,
			PlatformUserService platformUserService, TenantMemberService tenantMemberService,
			PlatformUserCredentialMapper credentialMapper, PasswordEncoder passwordEncoder, JdbcTemplate jdbc,
			PlatformTransactionManager transactionManager) {
		this.mockMvc = mockMvc;
		this.tenantMapper = tenantMapper;
		this.platformUserService = platformUserService;
		this.tenantMemberService = tenantMemberService;
		this.credentialMapper = credentialMapper;
		this.passwordEncoder = passwordEncoder;
		this.jdbc = jdbc;
		this.transactions = new TransactionTemplate(transactionManager);
	}

	@Test
	void readsOnlyTheSignedInUsersTenantsAndRolesFromMySql() throws Exception {
		Tenant companyA = createTenant("甲公司");
		Tenant companyB = createTenant("乙公司");
		Tenant companyC = createTenant("丙公司");
		String username = "my-role-" + UUID.randomUUID();
		String password = UUID.randomUUID().toString();
		long userId = platformUserService.createUser(username).getId();
		long otherUserId = platformUserService.createUser("other-user-" + UUID.randomUUID()).getId();
		assertThat(credentialMapper.insert(userId, passwordEncoder.encode(password))).isEqualTo(1);
		tenantMemberService.addMember(companyB.getId(), userId, TenantRole.MEMBER);
		tenantMemberService.addMember(companyA.getId(), userId, TenantRole.ADMIN);
		tenantMemberService.addMember(companyC.getId(), otherUserId, TenantRole.ADMIN);

		MockHttpSession session = logIn(username, password, userId);
		mockMvc.perform(get(MY_TENANTS).session(session).header("X-User-Id", otherUserId)
				.param("userId", Long.toString(otherUserId)))
				.andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(content().json("""
						{"items":[
						  {"tenantId":"%d","code":"%s","displayName":"甲公司"},
						  {"tenantId":"%d","code":"%s","displayName":"乙公司"}
						]}
						""".formatted(companyA.getId(), companyA.getCode(), companyB.getId(), companyB.getCode()),
						JsonCompareMode.STRICT));
		expectRole(session, companyA.getId(), TenantRole.ADMIN);
		expectRole(session, companyB.getId(), TenantRole.MEMBER);
		mockMvc.perform(get(ENDPOINT, companyC.getId()).session(session).header("X-User-Id", otherUserId)
				.param("userId", Long.toString(otherUserId)).param("role", "ADMIN"))
				.andExpect(status().isForbidden())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.code").value("TENANT_MEMBERSHIP_REQUIRED"));

		expectAuthenticationRequired(mockMvc.perform(get(MY_TENANTS)));
		expectAuthenticationRequired(mockMvc.perform(get(ENDPOINT, companyA.getId())));
		expectAuthenticationRequired(mockMvc.perform(get(ENDPOINT, companyA.getId())
				.header("X-User-Id", Long.toString(userId))));
	}

	@Test
	void returnsAnEmptyTenantListWhenTheSignedInUserHasNoMembership() throws Exception {
		String username = "no-memberships-" + UUID.randomUUID();
		String password = UUID.randomUUID().toString();
		long userId = platformUserService.createUser(username).getId();
		assertThat(credentialMapper.insert(userId, passwordEncoder.encode(password))).isEqualTo(1);

		mockMvc.perform(get(MY_TENANTS).session(logIn(username, password, userId)))
				.andExpect(status().isOk())
				.andExpect(content().json("""
						{"items":[]}
						""", JsonCompareMode.STRICT));
	}

	@Test
	void existingPlatformUserWithoutCredentialCannotLogin() throws Exception {
		String username = "no-credential-" + UUID.randomUUID();
		platformUserService.createUser(username);
		var csrf = AuthTestRequests.fetchCsrf(mockMvc, null);
		mockMvc.perform(AuthTestRequests.loginRequest(csrf, username, UUID.randomUUID().toString()))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(DeniedCaller.class)
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void rejectsUnauthorizedMemberAdditionWithoutWritingToMySql(DeniedCaller scenario) throws Exception {
		assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
		boolean callerBelongsToTarget = scenario == DeniedCaller.TARGET_COMPANY_MEMBER;
		TenantRole callerRole = callerBelongsToTarget ? TenantRole.MEMBER : TenantRole.ADMIN;
		String password = UUID.randomUUID().toString();
		DeniedAddition fixture = transactions.execute(status -> {
			long targetTenantId = createTenant("目标企业乙").getId();
			long callerTenantId = callerBelongsToTarget ? targetTenantId : createTenant("调用方企业甲").getId();
			var caller = platformUserService.createUser("denied-caller-" + UUID.randomUUID());
			var target = platformUserService.createUser("denied-target-" + UUID.randomUUID());
			assertThat(credentialMapper.insert(caller.getId(), passwordEncoder.encode(password))).isEqualTo(1);
			tenantMemberService.addMember(callerTenantId, caller.getId(), callerRole);
			return new DeniedAddition(targetTenantId, callerTenantId, caller.getId(), caller.getUsername(),
					target.getId(), target.getUsername());
		});

		try {
			assertThat(countMemberships(fixture.targetTenantId(), fixture.targetUserId())).isZero();
			assertThat(countMemberships(fixture.targetTenantId(), fixture.callerId()))
					.isEqualTo(callerBelongsToTarget ? 1 : 0);
			MockHttpSession session = logIn(fixture.callerUsername(), password, fixture.callerId());
			expectRole(session, fixture.callerTenantId(), callerRole);
			var csrf = AuthTestRequests.fetchCsrf(mockMvc, session);
			mockMvc.perform(post("/api/v1/tenants/{tenantId}/members", fixture.targetTenantId())
					.session(csrf.session()).header(csrf.headerName(), csrf.token()).contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"username":"%s"}
							""".formatted(fixture.targetUsername())))
					.andExpect(status().isForbidden())
					.andExpect(jsonPath("$.code").value("TENANT_ADMIN_REQUIRED"));

			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
			assertThat(countMemberships(fixture.targetTenantId(), fixture.targetUserId())).isZero();
		} finally {
			transactions.executeWithoutResult(status -> {
				jdbc.update("DELETE FROM tenant_member WHERE tenant_id IN (?, ?) AND user_id IN (?, ?)",
						fixture.targetTenantId(), fixture.callerTenantId(), fixture.callerId(), fixture.targetUserId());
				jdbc.update("DELETE FROM platform_user_credential WHERE user_id = ?", fixture.callerId());
				jdbc.update("DELETE FROM platform_user WHERE id IN (?, ?)", fixture.callerId(), fixture.targetUserId());
				jdbc.update("DELETE FROM tenant WHERE id IN (?, ?)", fixture.targetTenantId(), fixture.callerTenantId());
			});
		}
	}

	private long countMemberships(long tenantId, long userId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM tenant_member WHERE tenant_id = ? AND user_id = ?",
				Long.class, tenantId, userId);
	}

	private MockHttpSession logIn(String username, String password, long userId) throws Exception {
		var csrf = AuthTestRequests.fetchCsrf(mockMvc, null);
		return (MockHttpSession) mockMvc.perform(AuthTestRequests.loginRequest(csrf, username, password))
				.andExpect(status().isOk()).andExpect(jsonPath("$.userId").value(userId))
				.andReturn().getRequest().getSession(false);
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

	private Tenant createTenant(String displayName) {
		Tenant tenant = new Tenant();
		tenant.setCode("test-" + UUID.randomUUID());
		tenant.setDisplayName(displayName);
		assertThat(tenantMapper.insert(tenant)).isEqualTo(1);
		return tenant;
	}

	private enum DeniedCaller {
		TARGET_COMPANY_MEMBER,
		ADMIN_OF_OTHER_COMPANY
	}

	private record DeniedAddition(long targetTenantId, long callerTenantId, long callerId, String callerUsername,
			long targetUserId, String targetUsername) {
	}
}
