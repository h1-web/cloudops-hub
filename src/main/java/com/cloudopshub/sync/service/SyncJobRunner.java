package com.cloudopshub.sync.service;

import com.cloudopshub.audit.entity.AuditEvent;
import com.cloudopshub.audit.entity.AuditEvent.FailureReason;
import com.cloudopshub.audit.service.AuditLogWriter;
import com.cloudopshub.audit.service.AuditWriteException;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException;
import com.cloudopshub.cloudaccount.service.CloudAccountNotFoundException;
import com.cloudopshub.common.observability.SyncMetrics;
import com.cloudopshub.inventory.service.CloudResourceImportService;
import com.cloudopshub.sync.mapper.SyncJobMapper;
import com.cloudopshub.tenant.service.TenantAdminRequiredException;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SyncJobRunner {
	private static final Logger log = LoggerFactory.getLogger(SyncJobRunner.class);
	private final SyncJobMapper jobs;
	private final CloudResourceImportService inventory;
	private final AuditLogWriter audit;
	private final SyncMetrics metrics;
	private final TransactionTemplate transactions;
	private final int leaseSeconds;

	public SyncJobRunner(SyncJobMapper jobs, CloudResourceImportService inventory,
			AuditLogWriter audit, SyncMetrics metrics, PlatformTransactionManager transactionManager,
			@Value("${cloudops.sync.execution.lease-seconds:120}") int leaseSeconds) {
		if (leaseSeconds < 1) {
			throw new IllegalArgumentException("Sync execution lease must be at least one second");
		}
		this.jobs = jobs;
		this.inventory = inventory;
		this.audit = audit;
		this.metrics = metrics;
		this.transactions = new TransactionTemplate(transactionManager);
		this.leaseSeconds = leaseSeconds;
	}

	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public void run(long tenantId, long jobId) {
		var job = transactions.execute(status -> {
			if (jobs.claim(tenantId, jobId, leaseSeconds) == 0) {
				return null;
			}
			metrics.jobClaimed();
			var claimed = jobs.findClaimed(tenantId, jobId);
			if (claimed == null) {
				throw new IllegalStateException("Claimed sync job is missing");
			}
			return claimed;
		});
		if (job == null) {
			return;
		}
		int number = job.executionNumber();
		Integer resourceCount = null;
		long startedAt = System.nanoTime();
		try {
			var snapshots = inventory.readVmInstances(tenantId, job.cloudAccountId(), job.requestedByUserId());
			resourceCount = snapshots.size();
			var discarded = new boolean[1];
			transactions.executeWithoutResult(status -> {
				inventory.writeVmInstancesInTransaction(tenantId, job.cloudAccountId(), snapshots);
				if (jobs.lockRunningExecution(tenantId, jobId, number) == null
						|| jobs.succeed(tenantId, jobId, number, snapshots.size()) != 1) {
					status.setRollbackOnly();
					discarded[0] = true;
					log.info("Discarded sync results tenantId={} jobId={} executionNumber={}", tenantId, jobId, number);
					return;
				}
				audit.append(AuditEvent.syncExecutionSucceeded(tenantId, jobId, job.requestedByUserId(), number));
			});
			metrics.jobExecuted(discarded[0] ? "DISCARDED" : "SUCCEEDED", Duration.ofNanos(System.nanoTime() - startedAt));
		} catch (AuditWriteException | TransactionException exception) {
			// Leave recovery to the lease scanner when audit fails or the transaction outcome is uncertain.
			throw exception;
		} catch (RuntimeException exception) {
			recordFailure(tenantId, jobId, job.requestedByUserId(), number, resourceCount, exception);
			metrics.jobExecuted("FAILED", Duration.ofNanos(System.nanoTime() - startedAt));
		}
	}

	private void recordFailure(long tenantId, long jobId, long requesterId, int number, Integer resourceCount,
			RuntimeException exception) {
		var failure = failureCode(exception);
		log.warn("Sync job failed tenantId={} jobId={} executionNumber={} code={} exceptionType={}",
				tenantId, jobId, number, failure, exception.getClass().getSimpleName());
		transactions.executeWithoutResult(status -> {
			if (jobs.lockRunningExecution(tenantId, jobId, number) == null
					|| jobs.fail(tenantId, jobId, number, failure.name(), resourceCount) != 1) {
				log.info("Discarded sync failure tenantId={} jobId={} executionNumber={}", tenantId, jobId, number);
				return;
			}
			audit.append(AuditEvent.syncExecutionFailed(tenantId, jobId, requesterId, number, failure));
		});
	}

	private static FailureReason failureCode(RuntimeException exception) {
		if (exception instanceof TenantAdminRequiredException) return FailureReason.REQUESTER_NOT_ADMIN;
		if (exception instanceof CloudAccountNotFoundException) return FailureReason.CLOUD_ACCOUNT_NOT_FOUND;
		if (exception instanceof CloudInstanceReadException) return FailureReason.CLOUD_READ_FAILED;
		return FailureReason.SYNC_EXECUTION_FAILED;
	}

	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public void recoverExpired() {
		for (var job : jobs.findExpired(20)) {
			try {
				transactions.executeWithoutResult(status -> {
					if (jobs.expire(job.tenantId(), job.id(), job.executionNumber(), SyncJobRetryPolicy.INTERRUPTED) == 1) {
						audit.append(AuditEvent.syncExecutionInterrupted(job.tenantId(), job.id(),
								job.requestedByUserId(), job.executionNumber()));
						metrics.expiredRecovered();
					}
				});
			} catch (RuntimeException exception) {
				log.warn("Sync job recovery rolled back or could not be confirmed tenantId={} jobId={} executionNumber={} exceptionType={}",
						job.tenantId(), job.id(), job.executionNumber(), exception.getClass().getSimpleName());
			}
		}
	}
}
