package com.cloudopshub.inventory.controller;

import java.time.LocalDateTime;
import java.util.UUID;

import com.cloudopshub.cloudaccount.service.CloudAccountService;
import com.cloudopshub.identity.AuthTestRequests;
import com.cloudopshub.identity.mapper.PlatformUserCredentialMapper;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.inventory.mapper.CloudResourceMapper;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.service.TenantMemberService;
import com.cloudopshub.tenant.service.TenantService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfSystemProperty(named = "cloudops.mysql.integration", matches = "true")
@ActiveProfiles("mysql-it")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CloudResourceQueryIntegrationTest {
	private static final String ENDPOINT = "/api/v1/tenants/{tenantId}/resources";
	private static final String NORTH = "mock-cn-north";
	private static final String SOUTH = "mock-cn-south";
	private static final LocalDateTime OBSERVED_AT = LocalDateTime.parse("2026-12-10T02:00:00.123456");
	private static final String EMPTY_PAGE = "{\"items\":[],\"nextCursor\":null}";
	private static final String ACCOUNT_NOT_FOUND = """
			{"code":"CLOUD_ACCOUNT_NOT_FOUND","message":"云账号不存在"}
			""";
	private final MockMvc mvc;
	private final PlatformUserService users;
	private final PlatformUserCredentialMapper credentials;
	private final PasswordEncoder encoder;
	private final TenantService tenants;
	private final TenantMemberService members;
	private final CloudAccountService accounts;
	private final CloudResourceMapper resources;
	private final JdbcTemplate jdbc;
	private Fixture fixture;

	@Autowired
	CloudResourceQueryIntegrationTest(MockMvc mvc, PlatformUserService users, PlatformUserCredentialMapper credentials,
			PasswordEncoder encoder, TenantService tenants, TenantMemberService members, CloudAccountService accounts,
			CloudResourceMapper resources, JdbcTemplate jdbc) {
		this.mvc = mvc;
		this.users = users;
		this.credentials = credentials;
		this.encoder = encoder;
		this.tenants = tenants;
		this.members = members;
		this.accounts = accounts;
		this.resources = resources;
		this.jdbc = jdbc;
	}

	@BeforeEach
	void prepare() {
		var adminA = createUser();
		var adminB = createUser();
		var memberA = createUser();
		long tenantA = tenants.createTenant("query-" + UUID.randomUUID(), "甲公司", adminA.id()).getId();
		long tenantB = tenants.createTenant("query-" + UUID.randomUUID(), "乙公司", adminB.id()).getId();
		members.addMember(tenantA, memberA.id(), TenantRole.MEMBER);
		long accountA = accounts.registerMockAccount(tenantA, adminA.id(), "mock-acct-a", "甲账号").getId();
		long otherAccountA = accounts.registerMockAccount(tenantA, adminA.id(), "mock-aux", "甲备用账号").getId();
		long emptyAccountA = accounts.registerMockAccount(tenantA, adminA.id(), "mock-empty", "甲空账号").getId();
		long accountB = accounts.registerMockAccount(tenantB, adminB.id(), "mock-acct-b", "乙账号").getId();

		long first = insert(tenantA, accountA, "vm-001", "甲-网关", NORTH, "RUNNING");
		insert(tenantA, accountA, "vm-south", "甲-南区", SOUTH, "RUNNING");
		long middle = insert(tenantA, accountA, "vm-Case-A", "甲-应用", NORTH, "RUNNING");
		insert(tenantA, accountA, "vm-stopped", "甲-停机", NORTH, "STOPPED");
		long newest = insert(tenantA, accountA, "vm-newest", "甲-新应用", NORTH, "RUNNING");
		insert(tenantA, otherAccountA, "vm-aux", "甲-备用实例", NORTH, "RUNNING");
		insert(tenantB, accountB, "vm-001", "乙-网关", NORTH, "RUNNING");
		fixture = new Fixture(tenantA, accountA, emptyAccountA, accountB, adminA, memberA, adminB, first, middle, newest);
	}

	@Test
	void adminAndMemberUseRealSessionsAndOnlyReadTheirOwnTenant() throws Exception {
		assertTenantAResources(logIn(fixture.adminA()));
		assertTenantAResources(logIn(fixture.memberA()));
		mvc.perform(request(logIn(fixture.adminB())).param("cloudAccountId", Long.toString(fixture.accountA())))
				.andExpect(status().isForbidden()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.code").value("TENANT_MEMBERSHIP_REQUIRED"));
		mvc.perform(get(ENDPOINT, fixture.tenantA()).header("X-User-Id", fixture.adminA().id()))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
	}

	@Test
	void memberGetsTheSame404ForForeignOrMissingAccountAndAnEmptyPageForAnOwnedEmptyAccount() throws Exception {
		MockHttpSession session = logIn(fixture.memberA());
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cloud_account WHERE id = ?", Long.class, Long.MAX_VALUE))
				.isZero();
		for (long accountId : new long[]{fixture.accountB(), Long.MAX_VALUE}) {
			mvc.perform(request(session).param("cloudAccountId", Long.toString(accountId)))
					.andExpect(status().isNotFound()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
					.andExpect(content().json(ACCOUNT_NOT_FOUND, JsonCompareMode.STRICT));
		}
		expectEmpty(mvc.perform(request(session).param("cloudAccountId", Long.toString(fixture.emptyAccountA()))));
		expectEmpty(mvc.perform(request(session).param("region", "mock-not-found").param("status", "UNKNOWN")));
	}

	@Test
	void combinedFiltersPaginateInDescendingOrderWithAnExactFinalPage() throws Exception {
		MockHttpSession session = logIn(fixture.memberA());
		String cursor = Long.toString(fixture.middle());
		mvc.perform(filteredRequest(session).param("limit", "2"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2))
				.andExpect(jsonPath("$.items[0].resourceId").value(Long.toString(fixture.newest())))
				.andExpect(jsonPath("$.items[0].accountDisplayName").value("甲账号"))
				.andExpect(jsonPath("$.items[0].region").value(NORTH))
				.andExpect(jsonPath("$.items[0].status").value("RUNNING"))
				.andExpect(jsonPath("$.items[0].lastSeenAt").value("2026-12-10T02:00:00.123456Z"))
				.andExpect(jsonPath("$.items[1].resourceId").value(cursor))
				.andExpect(jsonPath("$.items[1].externalResourceId").value("vm-Case-A"))
				.andExpect(jsonPath("$.nextCursor").value(cursor));
		mvc.perform(filteredRequest(session).param("limit", "1").param("beforeId", cursor))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].resourceId").value(Long.toString(fixture.first())))
				.andExpect(jsonPath("$.nextCursor").value(nullValue()));
		expectEmpty(mvc.perform(filteredRequest(session).param("beforeId", Long.toString(fixture.first()))));
	}

	private void assertTenantAResources(MockHttpSession session) throws Exception {
		mvc.perform(request(session)).andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.items.length()").value(6))
				.andExpect(jsonPath("$.items[*].tenantId").value(org.hamcrest.Matchers.everyItem(
						org.hamcrest.Matchers.is(Long.toString(fixture.tenantA())))))
				.andExpect(jsonPath("$.items[0].accountDisplayName").value("甲备用账号"))
				.andExpect(jsonPath("$.items[5].displayName").value("甲-网关"))
				.andExpect(jsonPath("$.nextCursor").value(nullValue()));
	}

	private MockHttpServletRequestBuilder request(MockHttpSession session) {
		return get(ENDPOINT, fixture.tenantA()).session(session);
	}

	private MockHttpServletRequestBuilder filteredRequest(MockHttpSession session) {
		return request(session).param("cloudAccountId", Long.toString(fixture.accountA())).param("region", NORTH)
				.param("status", "RUNNING");
	}

	private static void expectEmpty(ResultActions response) throws Exception {
		response.andExpect(status().isOk()).andExpect(content().json(EMPTY_PAGE, JsonCompareMode.STRICT));
	}

	private TestUser createUser() {
		String username = "resource-query-" + UUID.randomUUID();
		String password = UUID.randomUUID().toString();
		long id = users.createUser(username).getId();
		credentials.insert(id, encoder.encode(password));
		return new TestUser(id, username, password);
	}

	private MockHttpSession logIn(TestUser user) throws Exception {
		var csrf = AuthTestRequests.fetchCsrf(mvc, null);
		return (MockHttpSession) mvc.perform(AuthTestRequests.loginRequest(csrf, user.username(), user.password()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.userId").value(user.id()))
				.andReturn().getRequest().getSession(false);
	}

	private long insert(long tenantId, long accountId, String externalId, String displayName, String region, String state) {
		resources.upsertObservation(tenantId, accountId, "VM_INSTANCE", region, externalId, displayName, state, OBSERVED_AT);
		return jdbc.queryForObject("""
				SELECT id FROM cloud_resource WHERE tenant_id = ? AND cloud_account_id = ? AND external_resource_id = ?
				""", Long.class, tenantId, accountId, externalId);
	}

	private record Fixture(long tenantA, long accountA, long emptyAccountA, long accountB, TestUser adminA,
			TestUser memberA, TestUser adminB, long first, long middle, long newest) {
	}

	private record TestUser(long id, String username, String password) {
	}
}
