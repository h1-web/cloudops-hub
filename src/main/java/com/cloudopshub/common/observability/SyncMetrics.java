package com.cloudopshub.common.observability;

import java.time.Duration;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

/**
 * Central definitions for CloudOps Hub business metrics. Metric names and tag values are stable
 * and low-cardinality (no tenant or job identifiers).
 */
@Component
public class SyncMetrics {
	private final MeterRegistry registry;

	public SyncMetrics(MeterRegistry registry) {
		this.registry = registry;
	}

	/** Records a sync job execution outcome: {@code SUCCEEDED}, {@code FAILED} or {@code DISCARDED}. */
	public void jobExecuted(String outcome, Duration duration) {
		Counter.builder("cloudops.sync.jobs.executed").tag("outcome", outcome).register(registry).increment();
		Timer.builder("cloudops.sync.execution.duration").tag("outcome", outcome).register(registry).record(duration);
	}

	public void jobClaimed() {
		Counter.builder("cloudops.sync.jobs.claimed").register(registry).increment();
	}

	public void retryQueued() {
		Counter.builder("cloudops.sync.retries.queued").register(registry).increment();
	}

	public void expiredRecovered() {
		Counter.builder("cloudops.sync.expired.recovered").register(registry).increment();
	}

	public void auditQuery(Duration duration) {
		Timer.builder("cloudops.audit.query.duration").register(registry).record(duration);
	}

	public void cloudHttpRead(String outcome, Duration duration) {
		Timer.builder("cloudops.cloud.http.read.duration").tag("outcome", outcome).register(registry).record(duration);
	}
}
