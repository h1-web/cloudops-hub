package com.cloudopshub.tenant;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.ConcurrentHashMap;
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
import com.cloudopshub.tenant.mapper.TenantMemberMapper;
import com.cloudopshub.tenant.service.TenantAdminRequiredException;
import com.cloudopshub.tenant.service.TenantLastAdminRequiredException;
import com.cloudopshub.tenant.service.TenantMemberAlreadyExistsException;
import com.cloudopshub.tenant.service.TenantMemberNotFoundException;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfSystemProperty(named = "cloudops.mysql.integration", matches = "true")
@ActiveProfiles("mysql-it")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(TenantMemberIntegrationTest.InsertBarrierConfiguration.class)
@Transactional
class TenantMemberIntegrationTest {

	private final TenantMapper tenantMapper;
	private final PlatformUserMapper platformUserMapper;
	private final PlatformUserService platformUserService;
	private final TenantMemberService tenantMemberService;
	private final JdbcTemplate jdbcTemplate;
	private final TransactionTemplate independentTransaction;
	private final MemberInsertInterceptor memberInsertInterceptor;

	@Autowired
	TenantMemberIntegrationTest(TenantMapper tenantMapper, PlatformUserMapper platformUserMapper,
			PlatformUserService platformUserService, TenantMemberService tenantMemberService, JdbcTemplate jdbcTemplate,
			PlatformTransactionManager transactionManager, MemberInsertInterceptor memberInsertInterceptor) {
		this.tenantMapper = tenantMapper;
		this.platformUserMapper = platformUserMapper;
		this.platformUserService = platformUserService;
		this.tenantMemberService = tenantMemberService;
		this.jdbcTemplate = jdbcTemplate;
		this.memberInsertInterceptor = memberInsertInterceptor;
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
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void concurrentAdminAdditionsCreateOneMemberAndPreserveTheExistingAdmin() throws Exception {
		AdminAddition setup = independentTransaction.execute(status -> {
			long tenantId = createTenant("Admin addition tenant");
			var admin = platformUserService.createUser("admin-" + UUID.randomUUID());
			var target = platformUserService.createUser("target-" + UUID.randomUUID());
			long adminMembershipId = tenantMemberService.addMember(tenantId, admin.getId(), TenantRole.ADMIN).getId();
			return new AdminAddition(tenantId, admin.getId(), admin.getUsername(), adminMembershipId,
					target.getId(), target.getUsername());
		});

		InsertGate gate = new InsertGate(setup.tenantId(), setup.targetId());
		try {
			memberInsertInterceptor.gate = gate;
			ExecutorService workers = Executors.newFixedThreadPool(2);
			try {
				Future<TenantMemberService.AddedMember> first = workers.submit(() -> tenantMemberService.addExistingUser(
						setup.tenantId(), setup.adminId(), setup.targetUsername()));
				Future<TenantMemberService.AddedMember> second = workers.submit(() -> tenantMemberService.addExistingUser(
						setup.tenantId(), setup.adminId(), setup.targetUsername()));
				assertThat(Stream.of(awaitJoin(first), awaitJoin(second)).flatMap(Optional::stream).toList())
						.containsExactly(new TenantMemberService.AddedMember(setup.targetUsername(), TenantRole.MEMBER));
				assertThat(gate.connections).as("transactions that reached the member insert").hasSize(2);
			} finally {
				workers.shutdownNow();
				assertThat(workers.awaitTermination(10, TimeUnit.SECONDS)).as("membership worker termination").isTrue();
			}

			assertThatThrownBy(() -> tenantMemberService.addExistingUser(setup.tenantId(), setup.adminId(), setup.adminUsername()))
					.isInstanceOf(TenantMemberAlreadyExistsException.class);
			independentTransaction.executeWithoutResult(status -> {
				assertThat(countMemberships(setup.tenantId(), setup.targetId())).isEqualTo(1);
				assertThat(tenantMemberService.requireMemberRole(setup.tenantId(), setup.targetId())).isEqualTo(TenantRole.MEMBER);
				assertThat(tenantMemberService.findMember(setup.tenantId(), setup.adminId())).hasValueSatisfying(admin -> {
					assertThat(admin.getId()).isEqualTo(setup.adminMembershipId());
					assertThat(admin.getRole()).isEqualTo(TenantRole.ADMIN);
				});
				long memberId = jdbcTemplate.queryForObject(
						"SELECT id FROM tenant_member WHERE tenant_id = ? AND user_id = ?",
						Long.class, setup.tenantId(), setup.targetId());
				assertThat(jdbcTemplate.queryForMap("""
						SELECT target_type, actor_type, actor_user_id, target_id, requested_by_user_id,
						       outcome, reason_code, execution_number
						FROM audit_log WHERE tenant_id = ? AND action = 'TENANT_MEMBER_ADDED'
						""", setup.tenantId()))
						.containsEntry("target_type", "TENANT_MEMBER").containsEntry("actor_type", "USER")
						.containsEntry("actor_user_id", setup.adminId()).containsEntry("target_id", memberId)
						.containsEntry("requested_by_user_id", null).containsEntry("outcome", "SUCCEEDED")
						.containsEntry("reason_code", null).containsEntry("execution_number", 0);
			});
		} finally {
			memberInsertInterceptor.gate = null;
			independentTransaction.executeWithoutResult(status -> {
				jdbcTemplate.update("DELETE FROM audit_log WHERE tenant_id = ?", setup.tenantId());
				jdbcTemplate.update("DELETE FROM tenant_member WHERE tenant_id = ? AND user_id IN (?, ?)",
						setup.tenantId(), setup.adminId(), setup.targetId());
				platformUserMapper.deleteById(setup.targetId());
				platformUserMapper.deleteById(setup.adminId());
				tenantMapper.deleteById(setup.tenantId());
			});
		}
	}

	@Test
	void roleChangeAndRemovalPreserveTheLastAdminInvariant() {
		long tenantId = createTenant("Last admin tenant");
		long adminA = platformUserService.createUser("admin-a-" + UUID.randomUUID()).getId();
		long adminB = platformUserService.createUser("admin-b-" + UUID.randomUUID()).getId();
		long member = platformUserService.createUser("member-" + UUID.randomUUID()).getId();
		tenantMemberService.addMember(tenantId, adminA, TenantRole.ADMIN);
		tenantMemberService.addMember(tenantId, adminB, TenantRole.ADMIN);
		tenantMemberService.addMember(tenantId, member, TenantRole.MEMBER);

		// An admin may demote another admin while a second admin remains.
		assertThat(tenantMemberService.changeRole(tenantId, adminA, adminB, TenantRole.MEMBER))
				.isEqualTo(TenantMemberService.ChangedMember.ROLE_UPDATED);
		assertThat(tenantMemberService.findMember(tenantId, adminB)).hasValueSatisfying(
				m -> assertThat(m.getRole()).isEqualTo(TenantRole.MEMBER));

		// adminA is now the last admin and cannot be demoted or removed.
		assertThatThrownBy(() -> tenantMemberService.changeRole(tenantId, adminA, adminA, TenantRole.MEMBER))
				.isInstanceOf(TenantLastAdminRequiredException.class);
		assertThatThrownBy(() -> tenantMemberService.removeMember(tenantId, adminA, adminA))
				.isInstanceOf(TenantLastAdminRequiredException.class);
		assertThat(tenantMemberService.findMember(tenantId, adminA)).hasValueSatisfying(
				m -> assertThat(m.getRole()).isEqualTo(TenantRole.ADMIN));

		// A member cannot manage roles or removals.
		assertThatThrownBy(() -> tenantMemberService.changeRole(tenantId, adminB, member, TenantRole.ADMIN))
				.isInstanceOf(TenantAdminRequiredException.class);
		assertThatThrownBy(() -> tenantMemberService.removeMember(tenantId, adminB, member))
				.isInstanceOf(TenantAdminRequiredException.class);

		// Removing a member succeeds; repeating it or targeting a non-member is NOT_FOUND.
		assertThat(tenantMemberService.removeMember(tenantId, adminA, member))
				.isEqualTo(TenantMemberService.RemovedMember.REMOVED);
		assertThat(tenantMemberService.findMember(tenantId, member)).isEmpty();
		assertThat(tenantMemberService.removeMember(tenantId, adminA, member))
				.isEqualTo(TenantMemberService.RemovedMember.NOT_FOUND);
		// Same-role change is idempotent: no write is needed, but the caller still succeeds.
		assertThat(tenantMemberService.changeRole(tenantId, adminA, adminB, TenantRole.MEMBER))
				.isEqualTo(TenantMemberService.ChangedMember.UNCHANGED);
		assertThatThrownBy(() -> tenantMemberService.changeRole(tenantId, adminA, 9_999_999L, TenantRole.ADMIN))
				.isInstanceOf(TenantMemberNotFoundException.class);
		assertThat(tenantMemberService.findMember(tenantId, adminB)).hasValueSatisfying(
				m -> assertThat(m.getRole()).isEqualTo(TenantRole.MEMBER));
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void concurrentDemotionsNeverLeaveATenantWithoutAnAdmin() throws Exception {
		long tenantId = createTenant("Concurrent demotion tenant");
		long adminA = platformUserService.createUser("concurrent-admin-a-" + UUID.randomUUID()).getId();
		long adminB = platformUserService.createUser("concurrent-admin-b-" + UUID.randomUUID()).getId();
		independentTransaction.executeWithoutResult(status -> {
			tenantMemberService.addMember(tenantId, adminA, TenantRole.ADMIN);
			tenantMemberService.addMember(tenantId, adminB, TenantRole.ADMIN);
		});
		try {
			ExecutorService workers = Executors.newFixedThreadPool(2);
			try {
				CyclicBarrier start = new CyclicBarrier(2);
				Future<String> a = workers.submit(() -> {
					awaitStart(start);
					try {
						return tenantMemberService.changeRole(tenantId, adminA, adminB, TenantRole.MEMBER).name();
					} catch (TenantLastAdminRequiredException | TenantAdminRequiredException exception) {
						return "REJECTED";
					}
				});
				Future<String> b = workers.submit(() -> {
					awaitStart(start);
					try {
						return tenantMemberService.changeRole(tenantId, adminB, adminA, TenantRole.MEMBER).name();
					} catch (TenantLastAdminRequiredException | TenantAdminRequiredException exception) {
						return "REJECTED";
					}
				});
				List<String> results = List.of(a.get(35, TimeUnit.SECONDS), b.get(35, TimeUnit.SECONDS));
				assertThat(results.stream().filter("ROLE_UPDATED"::equals).count())
						.as("exactly one concurrent demotion may win").isEqualTo(1);
				assertThat(results.stream().filter("REJECTED"::equals).count())
						.as("the other is rejected by the last-admin invariant or admin re-check").isEqualTo(1);
			} finally {
				workers.shutdownNow();
				assertThat(workers.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
			}
			Long admins = jdbcTemplate.queryForObject(
					"SELECT COUNT(*) FROM tenant_member WHERE tenant_id = ? AND role = 'ADMIN'", Long.class, tenantId);
			assertThat(admins).as("a tenant keeps at least one admin").isEqualTo(1L);
		} finally {
			independentTransaction.executeWithoutResult(status -> {
				jdbcTemplate.update("DELETE FROM tenant_member WHERE tenant_id = ?", tenantId);
				platformUserMapper.deleteById(adminA);
				platformUserMapper.deleteById(adminB);
				tenantMapper.deleteById(tenantId);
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
			awaitStart(readyToInsert);
			TenantMember joined = tenantMemberService.addMember(parents.tenantId(), parents.userId(), role);
			assertThat(joined.getRole()).isEqualTo(role);
			return joined;
		});
	}

	private static void awaitStart(CyclicBarrier ready) {
		try {
			ready.await(10, TimeUnit.SECONDS);
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Membership worker was interrupted", exception);
		} catch (BrokenBarrierException | TimeoutException exception) {
			throw new IllegalStateException("Membership workers did not reach the start barrier", exception);
		}
	}

	private static <T> Optional<T> awaitJoin(Future<T> join)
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

	private record AdminAddition(long tenantId, long adminId, String adminUsername, long adminMembershipId,
			long targetId, String targetUsername) {
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class InsertBarrierConfiguration {
		@Bean
		MemberInsertInterceptor memberInsertInterceptor() {
			return new MemberInsertInterceptor();
		}
	}

	@Intercepts(@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}))
	static final class MemberInsertInterceptor implements Interceptor {
		private static final String INSERT = TenantMemberMapper.class.getName() + ".insert";
		private volatile InsertGate gate;

		@Override
		public Object intercept(Invocation invocation) throws Throwable {
			InsertGate activeGate = gate;
			var statement = (MappedStatement) invocation.getArgs()[0];
			if (activeGate != null && INSERT.equals(statement.getId())
					&& invocation.getArgs()[1] instanceof TenantMember member && activeGate.matches(member)) {
				assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
				Connection connection = ((Executor) invocation.getTarget()).getTransaction().getConnection();
				assertThat(activeGate.connections.add(connection)).as("independent transaction connection").isTrue();
				awaitStart(activeGate.barrier);
			}
			return invocation.proceed();
		}
	}

	private static final class InsertGate {
		private final long tenantId;
		private final long userId;
		private final Set<Connection> connections = ConcurrentHashMap.newKeySet();
		private final CyclicBarrier barrier = new CyclicBarrier(2);

		private InsertGate(long tenantId, long userId) {
			this.tenantId = tenantId;
			this.userId = userId;
		}

		private boolean matches(TenantMember member) {
			return Objects.equals(member.getTenantId(), tenantId) && Objects.equals(member.getUserId(), userId)
					&& member.getRole() == TenantRole.MEMBER;
		}
	}
}
