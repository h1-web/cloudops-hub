package com.cloudopshub.sync.service;

import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException;
import com.cloudopshub.cloudaccount.service.CloudAccountNotFoundException;
import com.cloudopshub.inventory.service.CloudResourceImportService;
import com.cloudopshub.sync.mapper.SyncJobMapper;
import com.cloudopshub.tenant.service.TenantAdminRequiredException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SyncJobRunner {
	private static final Logger log = LoggerFactory.getLogger(SyncJobRunner.class);
	private final SyncJobMapper jobs;
	private final CloudResourceImportService inventory;
	private final TransactionTemplate transactions;
	private final int leaseSeconds;

	public SyncJobRunner(SyncJobMapper jobs, CloudResourceImportService inventory,
			PlatformTransactionManager transactionManager,
			@Value("${cloudops.sync.execution.lease-seconds:120}") int leaseSeconds) {
		if (leaseSeconds < 1) {
			throw new IllegalArgumentException("Sync execution lease must be at least one second");
		}
		this.jobs = jobs;
		this.inventory = inventory;
		this.transactions = new TransactionTemplate(transactionManager);
		this.leaseSeconds = leaseSeconds;
	}

	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public void run(long tenantId, long jobId) {
		var job = transactions.execute(status -> {
			if (jobs.claim(tenantId, jobId, leaseSeconds) == 0) {
				return null;
			}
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
		try {
			var snapshots = inventory.readVmInstances(tenantId, job.cloudAccountId(), job.requestedByUserId());
			resourceCount = snapshots.size();
			transactions.executeWithoutResult(status -> {
				inventory.writeVmInstancesInTransaction(tenantId, job.cloudAccountId(), snapshots);
				if (jobs.lockRunningExecution(tenantId, jobId, number) == null
						|| jobs.succeed(tenantId, jobId, number, snapshots.size()) != 1) {
					status.setRollbackOnly();
					log.info("Discarded sync results tenantId={} jobId={} executionNumber={}", tenantId, jobId, number);
				}
			});
		} catch (RuntimeException exception) {
			recordFailure(tenantId, jobId, number, resourceCount, exception);
		}
	}

	private void recordFailure(long tenantId, long jobId, int number, Integer resourceCount, RuntimeException exception) {
		var failure = failureCode(exception);
		log.warn("Sync job failed tenantId={} jobId={} executionNumber={} code={} exceptionType={}",
				tenantId, jobId, number, failure, exception.getClass().getSimpleName());
		transactions.executeWithoutResult(status -> {
			if (jobs.lockRunningExecution(tenantId, jobId, number) == null
					|| jobs.fail(tenantId, jobId, number, failure, resourceCount) != 1) {
				log.info("Discarded sync failure tenantId={} jobId={} executionNumber={}", tenantId, jobId, number);
			}
		});
	}

	private static String failureCode(RuntimeException exception) {
		if (exception instanceof TenantAdminRequiredException) return "REQUESTER_NOT_ADMIN";
		if (exception instanceof CloudAccountNotFoundException) return "CLOUD_ACCOUNT_NOT_FOUND";
		if (exception instanceof CloudInstanceReadException) return SyncJobRetryPolicy.READ_FAILED;
		return SyncJobRetryPolicy.EXECUTION_FAILED;
	}

	public void recoverExpired() {
		for (var job : jobs.findExpired(20)) {
			jobs.expire(job.tenantId(), job.id(), job.executionNumber(), SyncJobRetryPolicy.INTERRUPTED);
		}
	}
}
