package com.cloudopshub.cloudaccount.controller;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.cloudopshub.identity.AuthTestRequests;
import com.cloudopshub.identity.mapper.PlatformUserCredentialMapper;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.tenant.entity.Tenant;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.mapper.TenantMapper;
import com.cloudopshub.tenant.service.TenantMemberService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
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
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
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
class CloudAccountIntegrationTest {
	private static final String ENDPOINT = "/api/v1/tenants/{tenantId}/cloud-accounts";
	private final MockMvc mockMvc;
	private final TenantMapper tenantMapper;
	private final PlatformUserService platformUserService;
	private final TenantMemberService tenantMemberService;
	private final PlatformUserCredentialMapper credentialMapper;
	private final PasswordEncoder passwordEncoder;
	private final JdbcTemplate jdbc;
	private final TransactionTemplate transactions;

	@Autowired
	CloudAccountIntegrationTest(MockMvc mockMvc, TenantMapper tenantMapper, PlatformUserService platformUserService,
			TenantMemberService tenantMemberService, PlatformUserCredentialMapper credentialMapper,
			PasswordEncoder passwordEncoder, JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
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
	void registrationPreservesCaseAndUtcTimeAndOnlyConflictsWithinTheSameTenant() throws Exception {
		Fixture fixture = prepare();
		try {
			MockHttpSession adminA = logIn(fixture.adminA());
			Instant earliest = Instant.now().truncatedTo(ChronoUnit.MICROS);
			var original = register(adminA, fixture.tenantA(), "Account-A", "原始账号");
			Instant created = Instant.parse(original.createdAt());
			assertThat(original.createdAt()).endsWith("Z");
			assertThat(created).isBetween(earliest, Instant.now());
			var otherCase = register(adminA, fixture.tenantA(), "account-a", "小写账号");
			assertThat(otherCase.id()).isNotEqualTo(original.id());

			attemptRegistration(adminA, fixture.tenantA(), "Account-A", "不得覆盖")
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("CLOUD_ACCOUNT_ALREADY_EXISTS"));
			assertThat(count(fixture.tenantA(), "Account-A")).isEqualTo(1);
			assertThat(count(fixture.tenantA(), "account-a")).isEqualTo(1);
			assertThat(jdbc.queryForObject("SELECT display_name FROM cloud_account WHERE tenant_id = ? AND id = ?",
					String.class, fixture.tenantA(), Long.parseLong(original.id()))).isEqualTo("原始账号");
			Instant stored = jdbc.queryForObject("SELECT created_at FROM cloud_account WHERE tenant_id = ? AND id = ?",
					(rs, row) -> rs.getObject(1, LocalDateTime.class).toInstant(ZoneOffset.UTC),
					fixture.tenantA(), Long.parseLong(original.id()));
			assertThat(stored).isEqualTo(created);
			assertThat(jdbc.queryForList("""
					SELECT action, actor_type, actor_user_id, execution_number, outcome
					FROM audit_log WHERE tenant_id = ? AND target_type = 'CLOUD_ACCOUNT' AND target_id = ?
					""", fixture.tenantA(), Long.parseLong(original.id())))
					.containsExactly(java.util.Map.of("action", "CLOUD_ACCOUNT_REGISTERED", "actor_type", "USER",
							"actor_user_id", fixture.adminA().id(), "execution_number", 0, "outcome", "SUCCEEDED"));

			register(logIn(fixture.adminB()), fixture.tenantB(), "Account-A", "乙公司账号");
			assertThat(count(fixture.tenantB(), "Account-A")).isEqualTo(1);
		} finally {
			cleanUp(fixture);
		}
	}

	@Test
	void memberReadsOnlyItsTenantAcrossPagesAndDeniedWritesLeaveNoRows() throws Exception {
		Fixture fixture = prepare();
		try {
			MockHttpSession adminA = logIn(fixture.adminA());
			MockHttpSession memberA = logIn(fixture.memberA());
			long tenantA = fixture.tenantA();
			long tenantB = fixture.tenantB();
			var first = register(adminA, tenantA, "Account-1", "账号一");
			var second = register(adminA, tenantA, "Account-2", "账号二");
			var third = register(adminA, tenantA, "Account-3", "账号三");
			var fourth = register(adminA, tenantA, "Account-4", "账号四");
			register(logIn(fixture.adminB()), tenantB, "Account-B", "乙公司账号");

			mockMvc.perform(get(ENDPOINT, tenantA).session(memberA).param("limit", "2"))
					.andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
					.andExpect(jsonPath("$.items.length()").value(2))
					.andExpect(jsonPath("$.items[0].tenantId").value(Long.toString(tenantA)))
					.andExpect(jsonPath("$.items[0].cloudAccountId").value(fourth.id()))
					.andExpect(jsonPath("$.items[0].createdAt").value(fourth.createdAt()))
					.andExpect(jsonPath("$.items[1].cloudAccountId").value(third.id()))
					.andExpect(jsonPath("$.nextCursor").value(third.id()));
			mockMvc.perform(get(ENDPOINT, tenantA).session(memberA).param("limit", "2").param("beforeId", third.id()))
					.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2))
					.andExpect(jsonPath("$.items[0].cloudAccountId").value(second.id()))
					.andExpect(jsonPath("$.items[1].cloudAccountId").value(first.id()))
					.andExpect(jsonPath("$.nextCursor").value(nullValue()));
			mockMvc.perform(get(ENDPOINT, tenantA).session(memberA).param("beforeId", first.id()))
					.andExpect(status().isOk())
					.andExpect(content().json("{\"items\":[],\"nextCursor\":null}", JsonCompareMode.STRICT));

			assertThat(count(tenantA, "Denied-Member")).isZero();
			attemptRegistration(memberA, tenantA, "Denied-Member", "越权登记")
					.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TENANT_ADMIN_REQUIRED"));
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
			assertThat(count(tenantA, "Denied-Member")).isZero();
			mockMvc.perform(get(ENDPOINT, tenantB).session(adminA)).andExpect(status().isForbidden())
					.andExpect(jsonPath("$.code").value("TENANT_MEMBERSHIP_REQUIRED"));
			attemptRegistration(adminA, tenantB, "Denied-Cross-Tenant", "跨企业登记")
					.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("TENANT_ADMIN_REQUIRED"));
			assertThat(count(tenantB, "Denied-Cross-Tenant")).isZero();
		} finally {
			cleanUp(fixture);
		}
	}

	private Fixture prepare() {
		assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
		return transactions.execute(status -> {
			long tenantA = createTenant("甲公司");
			long tenantB = createTenant("乙公司");
			return new Fixture(tenantA, tenantB, createUser(tenantA, TenantRole.ADMIN),
					createUser(tenantA, TenantRole.MEMBER), createUser(tenantB, TenantRole.ADMIN));
		});
	}

	private long createTenant(String displayName) {
		Tenant tenant = new Tenant();
		tenant.setCode("cloud-account-" + UUID.randomUUID());
		tenant.setDisplayName(displayName);
		assertThat(tenantMapper.insert(tenant)).isEqualTo(1);
		return tenant.getId();
	}

	private TestUser createUser(long tenantId, TenantRole role) {
		String username = "cloud-account-" + UUID.randomUUID();
		String password = UUID.randomUUID().toString();
		long id = platformUserService.createUser(username).getId();
		assertThat(credentialMapper.insert(id, passwordEncoder.encode(password))).isEqualTo(1);
		tenantMemberService.addMember(tenantId, id, role);
		return new TestUser(id, username, password);
	}

	private void cleanUp(Fixture fixture) {
		transactions.executeWithoutResult(status -> {
			long adminA = fixture.adminA().id();
			long memberA = fixture.memberA().id();
			long adminB = fixture.adminB().id();
			jdbc.update("DELETE FROM audit_log WHERE tenant_id IN (?, ?)", fixture.tenantA(), fixture.tenantB());
			jdbc.update("DELETE FROM cloud_account WHERE tenant_id IN (?, ?)", fixture.tenantA(), fixture.tenantB());
			jdbc.update("DELETE FROM tenant_member WHERE tenant_id IN (?, ?) AND user_id IN (?, ?, ?)",
					fixture.tenantA(), fixture.tenantB(), adminA, memberA, adminB);
			jdbc.update("DELETE FROM platform_user_credential WHERE user_id IN (?, ?, ?)", adminA, memberA, adminB);
			jdbc.update("DELETE FROM platform_user WHERE id IN (?, ?, ?)", adminA, memberA, adminB);
			jdbc.update("DELETE FROM tenant WHERE id IN (?, ?)", fixture.tenantA(), fixture.tenantB());
		});
	}

	private MockHttpSession logIn(TestUser user) throws Exception {
		var csrf = AuthTestRequests.fetchCsrf(mockMvc, null);
		return (MockHttpSession) mockMvc.perform(AuthTestRequests.loginRequest(csrf, user.username(), user.password()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.userId").value(user.id()))
				.andReturn().getRequest().getSession(false);
	}

	private RegisteredAccount register(MockHttpSession session, long tenantId, String externalId, String displayName) throws Exception {
		String body = attemptRegistration(session, tenantId, externalId, displayName).andExpect(status().isCreated())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.tenantId").value(Long.toString(tenantId)))
				.andExpect(jsonPath("$.externalAccountId").value(externalId))
				.andExpect(jsonPath("$.displayName").value(displayName)).andReturn().getResponse().getContentAsString();
		return new RegisteredAccount(JsonPath.read(body, "$.cloudAccountId"), JsonPath.read(body, "$.createdAt"));
	}

	private ResultActions attemptRegistration(MockHttpSession session, long tenantId, String externalId, String displayName)
			throws Exception {
		var csrf = AuthTestRequests.fetchCsrf(mockMvc, session);
		return mockMvc.perform(post(ENDPOINT, tenantId).session(csrf.session()).header(csrf.headerName(), csrf.token())
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"provider":"MOCK","externalAccountId":"%s","displayName":"%s"}
						""".formatted(externalId, displayName)));
	}

	private long count(long tenantId, String externalId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM cloud_account WHERE tenant_id = ? AND external_account_id = ?",
				Long.class, tenantId, externalId);
	}

	private record Fixture(long tenantA, long tenantB, TestUser adminA, TestUser memberA, TestUser adminB) {
	}

	private record TestUser(long id, String username, String password) {
	}

	private record RegisteredAccount(String id, String createdAt) {
	}
}
