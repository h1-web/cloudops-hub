package com.cloudopshub.tenant;

import java.sql.SQLException;
import java.util.Locale;
import java.util.UUID;

import com.cloudopshub.identity.entity.PlatformUser;
import com.cloudopshub.identity.mapper.PlatformUserMapper;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.tenant.entity.Tenant;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.mapper.TenantMapper;
import com.cloudopshub.tenant.service.TenantMemberAlreadyExistsException;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfSystemProperty(named = "cloudops.mysql.integration", matches = "true")
@ActiveProfiles("mysql-it")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Transactional
class TenantMemberIntegrationTest {

	private final TenantMapper tenantMapper;
	private final PlatformUserMapper platformUserMapper;
	private final PlatformUserService platformUserService;
	private final TenantMemberService tenantMemberService;
	private final JdbcTemplate jdbcTemplate;

	@Autowired
	TenantMemberIntegrationTest(TenantMapper tenantMapper, PlatformUserMapper platformUserMapper,
			PlatformUserService platformUserService, TenantMemberService tenantMemberService, JdbcTemplate jdbcTemplate) {
		this.tenantMapper = tenantMapper;
		this.platformUserMapper = platformUserMapper;
		this.platformUserService = platformUserService;
		this.tenantMemberService = tenantMemberService;
		this.jdbcTemplate = jdbcTemplate;
	}

	@Test
	void readsRolesWithinEachTenantAndPreservesTheOriginalRoleAfterDuplicateJoin() {
		long userId = platformUserService.createUser("xiaolin-" + UUID.randomUUID()).getId();
		long companyA = createTenant("Company A");
		long companyB = createTenant("Company B");
		long companyC = createTenant("Company C");

		long firstMemberId = tenantMemberService.addMember(companyA, userId, TenantRole.ADMIN).getId();
		tenantMemberService.addMember(companyB, userId, TenantRole.MEMBER);

		assertThat(tenantMemberService.findMember(companyA, userId))
				.hasValueSatisfying(member -> assertThat(member.getRole()).isEqualTo(TenantRole.ADMIN));
		assertThat(tenantMemberService.findMember(companyB, userId))
				.hasValueSatisfying(member -> assertThat(member.getRole()).isEqualTo(TenantRole.MEMBER));
		assertThat(tenantMemberService.findMember(companyC, userId)).isEmpty();

		assertThatThrownBy(() -> tenantMemberService.addMember(companyA, userId, TenantRole.MEMBER))
				.isInstanceOf(TenantMemberAlreadyExistsException.class)
				.hasCauseInstanceOf(DuplicateKeyException.class);
		assertThat(tenantMemberService.findMember(companyA, userId)).hasValueSatisfying(member -> {
			assertThat(member.getId()).isEqualTo(firstMemberId);
			assertThat(member.getRole()).isEqualTo(TenantRole.ADMIN);
		});
	}

	@Test
	void storesNormalizedUsernameAndRejectsDuplicates() {
		String username = "xiaolin-" + UUID.randomUUID();
		String upperCaseUsername = username.toUpperCase(Locale.ROOT);
		PlatformUser user = platformUserService.createUser("  " + upperCaseUsername + "\t");

		assertThat(platformUserMapper.selectById(user.getId()).getUsername()).isEqualTo(username);
		assertThatThrownBy(() -> platformUserService.createUser(" " + username + " "))
				.isInstanceOf(DuplicateKeyException.class);
		assertThatThrownBy(() -> jdbcTemplate.update("INSERT INTO platform_user (username) VALUES (?)", upperCaseUsername))
				.isInstanceOf(DuplicateKeyException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", " \t\n", "\u00A0\u3000"})
	void rejectsBlankUsername(String username) {
		assertThatThrownBy(() -> platformUserService.createUser(username))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = {"OWNER", "admin", "MEMBER "})
	void databaseRejectsInvalidRole(String role) {
		long tenantId = createTenant("Company A");
		long userId = platformUserService.createUser("role-test-" + UUID.randomUUID()).getId();

		assertThatThrownBy(() -> jdbcTemplate.update(
				"INSERT INTO tenant_member (tenant_id, user_id, role) VALUES (?, ?, ?)", tenantId, userId, role))
				.isInstanceOf(DataAccessException.class)
				.hasStackTraceContaining("ck_tenant_member_role");
	}

	@Test
	void foreignKeysRejectMissingParents() {
		long tenantId = createTenant("Company A");
		long userId = platformUserService.createUser("fk-test-" + UUID.randomUUID()).getId();
		long missingId = Long.MIN_VALUE;

		assertForeignKeyViolation(() -> tenantMemberService.addMember(missingId, userId, TenantRole.MEMBER), 1216, 1452);
		assertForeignKeyViolation(() -> tenantMemberService.addMember(tenantId, missingId, TenantRole.MEMBER), 1216, 1452);
	}

	@Test
	void foreignKeysRestrictDeletingReferencedParents() {
		long tenantId = createTenant("Company A");
		long userId = platformUserService.createUser("restrict-test-" + UUID.randomUUID()).getId();
		tenantMemberService.addMember(tenantId, userId, TenantRole.MEMBER);

		assertForeignKeyViolation(() -> tenantMapper.deleteById(tenantId), 1217, 1451);
		assertForeignKeyViolation(() -> platformUserMapper.deleteById(userId), 1217, 1451);
	}

	private static void assertForeignKeyViolation(ThrowingCallable operation, int genericCode, int detailedCode) {
		assertThatThrownBy(operation).isInstanceOf(DataIntegrityViolationException.class)
				.rootCause().isInstanceOfSatisfying(SQLException.class, error -> {
					assertThat(error.getSQLState()).isEqualTo("23000");
					assertThat(error.getErrorCode()).isIn(genericCode, detailedCode);
				});
	}

	private long createTenant(String displayName) {
		Tenant tenant = new Tenant();
		tenant.setCode("test-" + UUID.randomUUID());
		tenant.setDisplayName(displayName);
		tenantMapper.insert(tenant);
		return tenant.getId();
	}
}
