package com.cloudopshub.cloudaccount.adapter;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException.Reason;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.AccountReference;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.Status;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.VmInstanceSnapshot;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MockCloudInstanceReaderTest {

	private static final Instant OBSERVED_AT = Instant.parse("2026-12-09T02:10:00Z");
	private static final AccountReference ACCOUNT_A = new AccountReference("MOCK", "mock-acct-a");
	private static final AccountReference ACCOUNT_B = new AccountReference("MOCK", "mock-acct-b");

	private final CloudInstanceReader reader = new MockCloudInstanceReader(
			Clock.fixed(OBSERVED_AT, ZoneOffset.ofHours(8)));

	@Test
	void readsAccountASnapshots() {
		assertThat(reader.readVmInstances(ACCOUNT_A))
				.containsExactly(
						new VmInstanceSnapshot("vm-001", "甲-网关", "mock-cn-north", Status.RUNNING, OBSERVED_AT),
						new VmInstanceSnapshot("vm-002", "甲-批处理", "mock-cn-south", Status.STOPPED, OBSERVED_AT))
				.extracting(VmInstanceSnapshot::resourceType)
				.containsOnly("VM_INSTANCE");
	}

	@Test
	void readsAccountBSnapshots() {
		assertThat(reader.readVmInstances(ACCOUNT_B)).containsExactly(
				new VmInstanceSnapshot("vm-001", "乙-应用", "mock-cn-north", Status.RUNNING, OBSERVED_AT),
				new VmInstanceSnapshot("vm-003", "乙-归档", "mock-cn-north", Status.STOPPED, OBSERVED_AT));
	}

	@Test
	void repeatedReadReturnsTheSameSnapshotsWithAFixedClock() {
		List<VmInstanceSnapshot> first = reader.readVmInstances(ACCOUNT_A);
		reader.readVmInstances(ACCOUNT_B);

		assertThat(first).isNotEmpty();
		assertThat(reader.readVmInstances(ACCOUNT_A)).isEqualTo(first);
	}

	@Test
	void sameExternalResourceIdResolvesWithinEachAccount() {
		assertThat(reader.readVmInstances(ACCOUNT_A))
				.filteredOn(vm -> vm.externalResourceId().equals("vm-001"))
				.extracting(VmInstanceSnapshot::displayName)
				.containsExactly("甲-网关");
		assertThat(reader.readVmInstances(ACCOUNT_B))
				.filteredOn(vm -> vm.externalResourceId().equals("vm-001"))
				.extracting(VmInstanceSnapshot::displayName)
				.containsExactly("乙-应用");
	}

	@Test
	void preservesResourceIdCaseAndMatchesAccountIdsExactly() {
		assertThat(reader.readVmInstances(new AccountReference("MOCK", "mock-acct-case")))
				.extracting(VmInstanceSnapshot::externalResourceId)
				.containsExactly("vm-Case-A");
		assertThat(reader.readVmInstances(new AccountReference("MOCK", "mock-acct-Case"))).isEmpty();
	}

	@Test
	void failedReadsAlwaysReportTheMockFailure() {
		AccountReference account = new AccountReference("MOCK", "mock-acct-fail");

		for (int attempt = 0; attempt < 2; attempt++) {
			assertThatThrownBy(() -> reader.readVmInstances(account))
					.isInstanceOfSatisfying(CloudInstanceReadException.class,
							error -> assertThat(error.reason()).isEqualTo(Reason.MOCK_FAILURE));
		}
	}

	@Test
	void accountsWithoutFixturesReadSuccessfullyWithAnEmptyList() {
		assertThat(reader.readVmInstances(new AccountReference("MOCK", "mock-acct-empty"))).isEmpty();
		assertThat(reader.readVmInstances(new AccountReference("MOCK", "other-account"))).isEmpty();
	}

	@Test
	void unsupportedProviderDoesNotReturnMockData() {
		assertThatThrownBy(() -> reader.readVmInstances(new AccountReference("OTHER", "mock-acct-a")))
				.isInstanceOfSatisfying(CloudInstanceReadException.class,
						error -> assertThat(error.reason()).isEqualTo(Reason.UNSUPPORTED_PROVIDER));
	}
}
