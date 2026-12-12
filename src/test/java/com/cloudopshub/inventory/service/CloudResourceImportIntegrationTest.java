package com.cloudopshub.inventory.service;

import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException.Reason;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.AccountReference;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.Status;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.VmInstanceSnapshot;
import com.cloudopshub.cloudaccount.adapter.MockCloudInstanceReader;
import com.cloudopshub.cloudaccount.service.CloudAccountNotFoundException;
import com.cloudopshub.cloudaccount.service.CloudAccountService;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.tenant.entity.Tenant;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.mapper.TenantMapper;
import com.cloudopshub.tenant.service.TenantAdminRequiredException;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;

@EnabledIfSystemProperty(named = "cloudops.mysql.integration", matches = "true")
@ActiveProfiles("mysql-it")
@SpringBootTest
class CloudResourceImportIntegrationTest {
	private static final AccountReference ACCOUNT_A = new AccountReference("MOCK", "mock-acct-a");
	private static final Instant OBSERVED_AT = Instant.parse("2026-12-10T02:00:00.123456789Z");

	private final CloudResourceImportService importer;
	private final CloudResourceBatchWriter writer;
	private final CloudAccountService accounts;
	private final TenantMapper tenants;
	private final TenantMemberService members;
	private final PlatformUserService users;
	private final JdbcTemplate jdbc;
	private final TransactionTemplate transactions;

	@MockitoSpyBean
	private MockCloudInstanceReader reader;
	private Fixture fixture;

	@Autowired
	CloudResourceImportIntegrationTest(CloudResourceImportService importer, CloudResourceBatchWriter writer,
			CloudAccountService accounts, TenantMapper tenants, TenantMemberService members, PlatformUserService users,
			JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
		this.importer = importer;
		this.writer = writer;
		this.accounts = accounts;
		this.tenants = tenants;
		this.members = members;
		this.users = users;
		this.jdbc = jdbc;
		this.transactions = new TransactionTemplate(transactionManager);
	}

	@BeforeEach
	void prepare() {
		fixture = transactions.execute(status -> {
			long tenantA = createTenant("甲公司");
			long tenantB = createTenant("乙公司");
			long admin = createUser();
			long member = createUser();
			members.addMember(tenantA, admin, TenantRole.ADMIN);
			members.addMember(tenantB, admin, TenantRole.ADMIN);
			members.addMember(tenantA, member, TenantRole.MEMBER);
			return new Fixture(tenantA, tenantB, admin, member,
					accounts.registerMockAccount(tenantA, admin, ACCOUNT_A.externalAccountId(), "甲账号").getId(),
					accounts.registerMockAccount(tenantB, admin, "mock-acct-b", "乙账号").getId(),
					accounts.registerMockAccount(tenantA, admin, "mock-acct-fail", "读取失败").getId());
		});
	}

	@AfterEach
	void cleanUp() {
		if (fixture == null) {
			return;
		}
		transactions.executeWithoutResult(status -> {
			jdbc.update("DELETE FROM audit_log WHERE tenant_id IN (?, ?)", fixture.tenantA(), fixture.tenantB());
			jdbc.update("DELETE FROM cloud_resource WHERE tenant_id IN (?, ?)", fixture.tenantA(), fixture.tenantB());
			jdbc.update("DELETE FROM cloud_account WHERE tenant_id IN (?, ?)", fixture.tenantA(), fixture.tenantB());
			jdbc.update("DELETE FROM tenant_member WHERE tenant_id IN (?, ?)", fixture.tenantA(), fixture.tenantB());
			jdbc.update("DELETE FROM platform_user WHERE id IN (?, ?)", fixture.admin(), fixture.member());
			jdbc.update("DELETE FROM tenant WHERE id IN (?, ?)", fixture.tenantA(), fixture.tenantB());
		});
	}

	@Test
	void readsOutsideTheCallerTransactionAndCommitsSeparateTenantResources() {
		doAnswer(invocation -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
			return invocation.callRealMethod();
		}).when(reader).readVmInstances(ACCOUNT_A);

		transactions.executeWithoutResult(status -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
			assertThat(importAccountA()).isEqualTo(2);
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
			status.setRollbackOnly();
		});
		assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
		assertThat(importer.importVmInstances(fixture.tenantB(), fixture.accountB(), fixture.admin())).isEqualTo(2);
		Resource gateway = resource(fixture.tenantA(), fixture.accountA(), "vm-001");
		Resource application = resource(fixture.tenantB(), fixture.accountB(), "vm-001");
		assertThat(gateway.displayName()).isEqualTo("甲-网关");
		assertThat(application.displayName()).isEqualTo("乙-应用");
		assertThat(gateway.id()).isNotEqualTo(application.id());
		assertThat(resourceCount(fixture.tenantA(), fixture.accountA())).isEqualTo(2);
		assertThat(resourceCount(fixture.tenantB(), fixture.accountB())).isEqualTo(2);
		assertThat(importAccountA()).isEqualTo(2);
		assertThat(resource(fixture.tenantA(), fixture.accountA(), "vm-001").id()).isEqualTo(gateway.id());
		assertThat(resourceCount(fixture.tenantA(), fixture.accountA())).isEqualTo(2);
	}

	@Test
	void newerObservationUpdatesTheOriginalRowAndOlderOrEqualObservationsLeaveItUnchanged() {
		doReturn(List.of(snapshot(" vm-Case-A ", "初始名称", Status.RUNNING, OBSERVED_AT),
				snapshot("vm-case-a", "另一个实例", Status.UNKNOWN, OBSERVED_AT)))
				.when(reader).readVmInstances(ACCOUNT_A);
		assertThat(importAccountA()).isEqualTo(2);
		Resource original = resource(fixture.tenantA(), fixture.accountA(), "vm-Case-A");
		Resource missingFromNextBatch = resource(fixture.tenantA(), fixture.accountA(), "vm-case-a");
		assertThat(original.lastSeenAt()).isEqualTo(OBSERVED_AT.truncatedTo(ChronoUnit.MICROS));
		assertThat(original.id()).isNotEqualTo(missingFromNextBatch.id());
		assertThat(original.createdAt()).isEqualTo(original.updatedAt());

		Instant newer = OBSERVED_AT.plusSeconds(2);
		doReturn(List.of(snapshot("vm-Case-A", "较新名称", Status.STOPPED, newer))).when(reader).readVmInstances(ACCOUNT_A);
		assertThat(importAccountA()).isEqualTo(1);
		Resource updated = resource(fixture.tenantA(), fixture.accountA(), "vm-Case-A");
		assertThat(updated.id()).isEqualTo(original.id());
		assertThat(updated.displayName()).isEqualTo("较新名称");
		assertThat(updated.status()).isEqualTo("STOPPED");
		assertThat(updated.lastSeenAt()).isEqualTo(newer.truncatedTo(ChronoUnit.MICROS));
		assertThat(updated.createdAt()).isEqualTo(original.createdAt());
		assertThat(updated.updatedAt()).isAfterOrEqualTo(original.updatedAt());

		doReturn(List.of(snapshot("vm-Case-A", "过时名称", Status.RUNNING, OBSERVED_AT),
				snapshot("vm-Case-A", "同一微秒", Status.UNKNOWN, newer.plusNanos(1))))
				.when(reader).readVmInstances(ACCOUNT_A);
		assertThat(importAccountA()).isEqualTo(2);
		assertThat(resource(fixture.tenantA(), fixture.accountA(), "vm-Case-A")).isEqualTo(updated);
		assertThat(resource(fixture.tenantA(), fixture.accountA(), "vm-case-a")).isEqualTo(missingFromNextBatch);
		assertThat(resourceCount(fixture.tenantA(), fixture.accountA())).isEqualTo(2);
	}

	@Test
	void emptyReadKeepsExistingRowsAndMockFailureWritesNothing() {
		assertThat(importAccountA()).isEqualTo(2);
		Resource resource = resource(fixture.tenantA(), fixture.accountA(), "vm-001");
		doReturn(List.of()).when(reader).readVmInstances(ACCOUNT_A);
		assertThat(importAccountA()).isZero();
		assertThat(resource(fixture.tenantA(), fixture.accountA(), "vm-001")).isEqualTo(resource);
		assertThat(resourceCount(fixture.tenantA(), fixture.accountA())).isEqualTo(2);

		assertThatThrownBy(() -> importer.importVmInstances(fixture.tenantA(), fixture.failingAccount(), fixture.admin()))
				.isInstanceOfSatisfying(CloudInstanceReadException.class,
						error -> assertThat(error.reason()).isEqualTo(Reason.MOCK_FAILURE));
		assertThat(resourceCount(fixture.tenantA(), fixture.failingAccount())).isZero();
	}

	@Test
	void serviceAndCompositeForeignKeyRejectCrossTenantAssociations() {
		assertThatThrownBy(() -> importer.importVmInstances(fixture.tenantA(), fixture.accountA(), fixture.member()))
				.isInstanceOf(TenantAdminRequiredException.class);
		assertThatThrownBy(() -> importer.importVmInstances(fixture.tenantA(), fixture.accountB(), fixture.admin()))
				.isInstanceOf(CloudAccountNotFoundException.class);
		assertThat(resourceCount(fixture.tenantA(), fixture.accountA())).isZero();
		assertThat(resourceCount(fixture.tenantB(), fixture.accountB())).isZero();

		// Bypass the service to prove the database independently rejects the wrong tenant/account pair.
		var failure = catchThrowableOfType(DataIntegrityViolationException.class,
				() -> writer.write(fixture.tenantA(), fixture.accountB(),
						List.of(snapshot("vm-001", "跨企业实例", Status.RUNNING, OBSERVED_AT))));
		assertThat(failure).isNotNull().hasMessageContaining("INSERT INTO cloud_resource");
		assertThat(failure.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class, error -> {
			assertThat(error.getSQLState()).isEqualTo("23000");
			assertThat(error.getErrorCode()).isIn(1216, 1452);
		});
		assertThat(resourceCount(fixture.tenantA(), fixture.accountB())).isZero();
	}

	@Test
	void secondWriteFailureRollsBackTheEntireBatch() {
		assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
		doReturn(List.of(snapshot("vm-valid", "有效实例", Status.RUNNING, OBSERVED_AT),
				snapshot("vm-invalid", null, Status.RUNNING, OBSERVED_AT))).when(reader).readVmInstances(ACCOUNT_A);
		var failure = catchThrowableOfType(DataIntegrityViolationException.class, this::importAccountA);
		assertThat(failure).isNotNull();
		assertThat(failure.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class, error -> {
			assertThat(error.getSQLState()).isEqualTo("23000");
			assertThat(error.getErrorCode()).isEqualTo(1048);
			assertThat(error.getMessage()).contains("display_name");
		});
		assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
		assertThat(resourceCount(fixture.tenantA(), fixture.accountA())).isZero();
	}

	@Test
	void concurrentUpsertsStoreOneRowWithTheNewestObservation() throws Exception {
		var start = new CyclicBarrier(2);
		var executor = Executors.newFixedThreadPool(2);
		Instant newer = OBSERVED_AT.plusSeconds(2);
		try {
			var olderWrite = executor.submit(() -> {
				start.await(10, TimeUnit.SECONDS);
				writer.write(fixture.tenantA(), fixture.accountA(),
						List.of(snapshot("vm-concurrent", "较早观测", Status.RUNNING, OBSERVED_AT)));
				return null;
			});
			var newerWrite = executor.submit(() -> {
				start.await(10, TimeUnit.SECONDS);
				writer.write(fixture.tenantA(), fixture.accountA(),
						List.of(snapshot("vm-concurrent", "较新观测", Status.STOPPED, newer)));
				return null;
			});
			olderWrite.get(15, TimeUnit.SECONDS);
			newerWrite.get(15, TimeUnit.SECONDS);
		} finally {
			executor.shutdownNow();
			assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
		}
		assertThat(resourceCount(fixture.tenantA(), fixture.accountA())).isOne();
		Resource result = resource(fixture.tenantA(), fixture.accountA(), "vm-concurrent");
		assertThat(result.displayName()).isEqualTo("较新观测");
		assertThat(result.status()).isEqualTo("STOPPED");
		assertThat(result.lastSeenAt()).isEqualTo(newer.truncatedTo(ChronoUnit.MICROS));
	}

	private long createTenant(String name) {
		var tenant = new Tenant();
		tenant.setCode("inventory-" + UUID.randomUUID());
		tenant.setDisplayName(name);
		tenants.insert(tenant);
		return tenant.getId();
	}

	private long createUser() {
		return users.createUser("inventory-" + UUID.randomUUID()).getId();
	}

	private int importAccountA() {
		return importer.importVmInstances(fixture.tenantA(), fixture.accountA(), fixture.admin());
	}

	private long resourceCount(long tenantId, long accountId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM cloud_resource WHERE tenant_id = ? AND cloud_account_id = ?",
				Long.class, tenantId, accountId);
	}

	private Resource resource(long tenantId, long accountId, String externalId) {
		return jdbc.queryForObject("""
				SELECT id, display_name, status, last_seen_at, created_at, updated_at FROM cloud_resource
				WHERE tenant_id = ? AND cloud_account_id = ? AND external_resource_id = ?
				""", (rs, row) -> new Resource(rs.getLong("id"), rs.getString("display_name"), rs.getString("status"),
					rs.getObject("last_seen_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
					rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
					rs.getObject("updated_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)), tenantId, accountId, externalId);
	}

	private static VmInstanceSnapshot snapshot(String externalId, String name, Status status, Instant observedAt) {
		return new VmInstanceSnapshot(externalId, name, "mock-cn-north", status, observedAt);
	}

	private record Fixture(long tenantA, long tenantB, long admin, long member, long accountA, long accountB,
			long failingAccount) {
	}

	private record Resource(long id, String displayName, String status, Instant lastSeenAt, Instant createdAt,
			Instant updatedAt) {
	}
}
