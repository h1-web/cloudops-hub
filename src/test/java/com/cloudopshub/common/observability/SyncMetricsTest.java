package com.cloudopshub.common.observability;

import java.time.Duration;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SyncMetricsTest {
	private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
	private final SyncMetrics metrics = new SyncMetrics(registry);

	@Test
	void recordsExecutionOutcomesAsCountersAndTimers() {
		metrics.jobExecuted("SUCCEEDED", Duration.ofMillis(12));
		metrics.jobExecuted("SUCCEEDED", Duration.ofMillis(8));
		metrics.jobExecuted("FAILED", Duration.ofMillis(3));

		assertThat(registry.get("cloudops.sync.jobs.executed").tag("outcome", "SUCCEEDED").counter().count())
				.isEqualTo(2.0);
		assertThat(registry.get("cloudops.sync.jobs.executed").tag("outcome", "FAILED").counter().count())
				.isEqualTo(1.0);
		assertThat(registry.get("cloudops.sync.execution.duration").tag("outcome", "SUCCEEDED").timer().count())
				.isEqualTo(2L);
		assertThat(registry.get("cloudops.sync.execution.duration").tag("outcome", "FAILED").timer().count())
				.isEqualTo(1L);
	}

	@Test
	void recordsClaimRetryRecoveryAndQueryTimers() {
		metrics.jobClaimed();
		metrics.retryQueued();
		metrics.expiredRecovered();
		metrics.auditQuery(Duration.ofMillis(5));
		metrics.cloudHttpRead("ok", Duration.ofMillis(2));
		metrics.cloudHttpRead("failed", Duration.ofMillis(4));

		assertThat(registry.get("cloudops.sync.jobs.claimed").counter().count()).isEqualTo(1.0);
		assertThat(registry.get("cloudops.sync.retries.queued").counter().count()).isEqualTo(1.0);
		assertThat(registry.get("cloudops.sync.expired.recovered").counter().count()).isEqualTo(1.0);
		assertThat(registry.get("cloudops.audit.query.duration").timer().count()).isEqualTo(1L);
		assertThat(registry.get("cloudops.cloud.http.read.duration").tag("outcome", "ok").timer().count())
				.isEqualTo(1L);
		assertThat(registry.get("cloudops.cloud.http.read.duration").tag("outcome", "failed").timer().count())
				.isEqualTo(1L);
	}
}
