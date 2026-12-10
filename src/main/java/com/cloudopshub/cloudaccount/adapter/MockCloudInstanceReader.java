package com.cloudopshub.cloudaccount.adapter;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException.Reason;
import com.cloudopshub.cloudaccount.service.CloudAccountService;
import org.springframework.stereotype.Component;

@Component
public final class MockCloudInstanceReader implements CloudInstanceReader {
	private static final Map<String, List<MockInstance>> INSTANCES_BY_ACCOUNT = Map.of(
			"mock-acct-a", List.of(
					new MockInstance("vm-001", "甲-网关", "mock-cn-north", Status.RUNNING),
					new MockInstance("vm-002", "甲-批处理", "mock-cn-south", Status.STOPPED)),
			"mock-acct-b", List.of(
					new MockInstance("vm-001", "乙-应用", "mock-cn-north", Status.RUNNING),
					new MockInstance("vm-003", "乙-归档", "mock-cn-north", Status.STOPPED)),
			"mock-acct-case", List.of(new MockInstance("vm-Case-A", "大小写验证", "mock-cn-north", Status.UNKNOWN)));

	private final Clock clock;

	public MockCloudInstanceReader() {
		this(Clock.systemUTC());
	}

	MockCloudInstanceReader(Clock clock) {
		this.clock = clock;
	}

	@Override
	public List<VmInstanceSnapshot> readVmInstances(AccountReference account) {
		if (!CloudAccountService.MOCK_PROVIDER.equals(account.provider())) {
			throw new CloudInstanceReadException(Reason.UNSUPPORTED_PROVIDER, "Cloud provider is not supported");
		}
		if ("mock-acct-fail".equals(account.externalAccountId())) {
			throw new CloudInstanceReadException(Reason.MOCK_FAILURE, "Simulated VM instance read failure");
		}
		Instant observedAt = clock.instant();
		return INSTANCES_BY_ACCOUNT.getOrDefault(account.externalAccountId(), List.of()).stream()
				.map(vm -> new VmInstanceSnapshot(vm.externalResourceId(), vm.displayName(), vm.region(),
						vm.status(), observedAt))
				.toList();
	}

	private record MockInstance(String externalResourceId, String displayName, String region, Status status) {
	}
}
