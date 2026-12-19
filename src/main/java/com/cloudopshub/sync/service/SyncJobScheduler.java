package com.cloudopshub.sync.service;

import com.cloudopshub.common.observability.TraceContext;
import com.cloudopshub.sync.mapper.SyncJobMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "cloudops.sync.execution.enabled", havingValue = "true")
class SyncJobScheduler {
	private static final Logger log = LoggerFactory.getLogger(SyncJobScheduler.class);
	private final SyncJobMapper jobs;
	private final SyncJobRunner runner;

	SyncJobScheduler(SyncJobMapper jobs, SyncJobRunner runner) {
		this.jobs = jobs;
		this.runner = runner;
	}

	@Bean
	ThreadPoolTaskScheduler syncJobTaskScheduler() {
		var scheduler = new ThreadPoolTaskScheduler();
		scheduler.setPoolSize(2);
		return scheduler;
	}

	@Scheduled(scheduler = "syncJobTaskScheduler", fixedDelayString = "${cloudops.sync.execution.poll-delay:5s}")
	void runPendingJobs() {
		try (var scope = TraceContext.openScope()) {
			for (var job : jobs.findPending(20)) {
				try {
					runner.run(job.tenantId(), job.id());
				} catch (RuntimeException exception) {
					log.warn("Sync job state could not be persisted tenantId={} jobId={} exceptionType={} traceId={}",
							job.tenantId(), job.id(), exception.getClass().getSimpleName(), scope.traceId());
				}
			}
		}
	}

	@Scheduled(scheduler = "syncJobTaskScheduler", fixedDelayString = "${cloudops.sync.execution.poll-delay:5s}")
	void recoverExpiredJobs() {
		try (var scope = TraceContext.openScope()) {
			runner.recoverExpired();
		}
	}
}
