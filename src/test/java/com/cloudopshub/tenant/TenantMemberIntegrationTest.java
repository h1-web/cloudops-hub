package com.cloudopshub.tenant;

import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

import com.cloudopshub.identity.entity.PlatformUser;
import com.cloudopshub.identity.mapper.PlatformUserMapper;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.tenant.entity.Tenant;
import com.cloudopshub.tenant.entity.TenantMember;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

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
	private final TransactionTemplate independentTransaction;

	@Autowired
	TenantMemberIntegrationTest(TenantMapper tenantMapper, PlatformUserMapper platformUserMapper,
			PlatformUserService platformUserService, TenantMemberService tenantMemberService, JdbcTemplate jdbcTemplate,
			PlatformTransactionManager transactionManager) {
		this.tenantMapper = tenantMapper;
		this.platformUserMapper = platformUserMapper;
		this.platformUserService = platformUserService;
		this.tenantMemberService = tenantMemberService;
		this.jdbcTemplate = jdbcTemplate;
		this.independentTransaction = new TransactionTemplate(transactionManager);
		this.independentTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		this.independentTransaction.setTimeout(30);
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
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void concurrentDuplicateJoinCommitsExactlyOneMembership() throws Exception {
		// Commit both parent rows before either worker starts its transaction.
		MemberParents parents = independentTransaction.execute(status -> new MemberParents(
				createTenant("Concurrent join tenant"),
				platformUserService.createUser("concurrent-join-" + UUID.randomUUID()).getId()));

		try {
			ExecutorService workers = Executors.newFixedThreadPool(2);
			try {
				CyclicBarrier readyToInsert = new CyclicBarrier(2);
				Future<TenantMember> admin = workers.submit(() -> joinAtBarrier(parents, TenantRole.ADMIN, readyToInsert));
				Future<TenantMember> member = workers.submit(() -> joinAtBarrier(parents, TenantRole.MEMBER, readyToInsert));
				List<TenantMember> successfulJoins = Stream.of(awaitJoin(admin), awaitJoin(member))
						.flatMap(Optional::stream)
						.toList();
				assertThat(successfulJoins).hasSize(1);
				TenantMember winner = successfulJoins.get(0);
				assertThat(winner.getId()).isPositive();

				independentTransaction.executeWithoutResult(status -> {
					assertThat(countMemberships(parents.tenantId(), parents.userId())).isEqualTo(1);
					assertThat(tenantMemberService.findMember(parents.tenantId(), parents.userId()))
							.hasValueSatisfying(stored -> {
								assertThat(stored.getId()).isEqualTo(winner.getId());
								assertThat(stored.getRole()).isEqualTo(winner.getRole());
							});
				});
			} finally {
				workers.shutdownNow();
				assertThat(workers.awaitTermination(10, TimeUnit.SECONDS))
						.as("membership worker termination").isTrue();
			}
		} finally {
			independentTransaction.executeWithoutResult(status -> {
				jdbcTemplate.update("DELETE FROM tenant_member WHERE tenant_id = ? AND user_id = ?",
						parents.tenantId(), parents.userId());
				platformUserMapper.deleteById(parents.userId());
				tenantMapper.deleteById(parents.tenantId());
			});
		}
	}

	@Test
	void serviceRejectsNullRoleWithoutInsertingMembership() {
		long tenantId = createTenant("Null service role tenant");
		long userId = platformUserService.createUser("null-service-role-" + UUID.randomUUID()).getId();

		assertThatThrownBy(() -> tenantMemberService.addMember(tenantId, userId, null))
				.isInstanceOf(NullPointerException.class)
				.hasMessage("Role is required");
		assertThat(countMemberships(tenantId, userId)).isZero();
	}

	@Test
	void databaseRejectsSqlNullRoleWithoutInsertingMembership() {
		long tenantId = createTenant("Null SQL role tenant");
		long userId = platformUserService.createUser("null-sql-role-" + UUID.randomUUID()).getId();

		assertThatThrownBy(() -> jdbcTemplate.update(
				"INSERT INTO tenant_member (tenant_id, user_id, role) VALUES (?, ?, NULL)", tenantId, userId))
				.rootCause().isInstanceOfSatisfying(SQLException.class, error -> {
					assertThat(error.getSQLState()).isEqualTo("23000");
					assertThat(error.getErrorCode()).isEqualTo(1048);
					assertThat(error.getMessage()).contains("'role'");
				});
		assertThat(countMemberships(tenantId, userId)).isZero();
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

	private TenantMember joinAtBarrier(MemberParents parents, TenantRole role, CyclicBarrier readyToInsert) {
		return independentTransaction.execute(status -> {
			try {
				readyToInsert.await(10, TimeUnit.SECONDS);
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException("Membership worker was interrupted", exception);
			} catch (BrokenBarrierException | TimeoutException exception) {
				throw new IllegalStateException("Membership workers did not reach the insert barrier", exception);
			}
			TenantMember joined = tenantMemberService.addMember(parents.tenantId(), parents.userId(), role);
			assertThat(joined.getRole()).isEqualTo(role);
			return joined;
		});
	}

	private static Optional<TenantMember> awaitJoin(Future<TenantMember> join)
			throws InterruptedException, ExecutionException, TimeoutException {
		try {
			return Optional.of(join.get(35, TimeUnit.SECONDS));
		} catch (ExecutionException exception) {
			if (exception.getCause() instanceof TenantMemberAlreadyExistsException conflict) {
				assertThat(conflict).hasCauseInstanceOf(DuplicateKeyException.class);
				return Optional.empty();
			}
			throw exception;
		}
	}

	private Long countMemberships(long tenantId, long userId) {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM tenant_member WHERE tenant_id = ? AND user_id = ?",
				Long.class, tenantId, userId);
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

	private record MemberParents(long tenantId, long userId) {
	}
}
