package com.cloudopshub.cloudaccount.adapter;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException.Reason;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.AccountReference;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.Status;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.VmInstanceSnapshot;
import com.cloudopshub.common.observability.SyncMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CloudInstanceReaderRouterTest {
	private static final Instant OBSERVED_AT = Instant.parse("2026-12-14T02:10:00Z");
	private static final Clock CLOCK = Clock.fixed(OBSERVED_AT, ZoneOffset.UTC);
	private final MockCloudInstanceReader mockReader = new MockCloudInstanceReader(CLOCK);
	private final HttpCloudInstanceReader httpReader = new HttpCloudInstanceReader("http://unused", CLOCK,
			HttpClient.newHttpClient(), Duration.ofMillis(1000), 1, 50,
			new SyncMetrics(new SimpleMeterRegistry())) {
		@Override
		public List<VmInstanceSnapshot> readVmInstances(AccountReference account) {
			return List.of(new VmInstanceSnapshot("vm-http-001", "HTTP-网关", "http-cn-north", Status.RUNNING, OBSERVED_AT));
		}
	};
	private final CloudInstanceReaderRouter router = new CloudInstanceReaderRouter(mockReader, httpReader);

	@Test
	void routesMockAccountsToTheMockReader() {
		assertThat(router.readVmInstances(new AccountReference("MOCK", "mock-acct-a")))
				.extracting(VmInstanceSnapshot::displayName).containsExactly("甲-网关", "甲-批处理");
	}

	@Test
	void routesHttpAccountsToTheHttpReader() {
		assertThat(router.readVmInstances(new AccountReference("HTTP", "acct-http-a")))
				.extracting(VmInstanceSnapshot::displayName).containsExactly("HTTP-网关");
	}

	@Test
	void rejectsUnknownProvidersWithoutCallingAnyReader() {
		assertThatThrownBy(() -> router.readVmInstances(new AccountReference("AWS", "acct")))
				.isInstanceOfSatisfying(CloudInstanceReadException.class,
						error -> assertThat(error.reason()).isEqualTo(Reason.UNSUPPORTED_PROVIDER));
	}
}
