package com.cloudopshub.sync.service;

import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException;
import com.cloudopshub.cloudaccount.service.CloudAccountNotFoundException;
import com.cloudopshub.inventory.service.CloudResourceImportService;
import com.cloudopshub.sync.mapper.SyncJobMapper;
import com.cloudopshub.tenant.service.TenantAdminRequiredException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

	public SyncJobRunner(SyncJobMapper jobs, CloudResourceImportService inventory,
			PlatformTransactionManager transactionManager) {
		this.jobs = jobs;
		this.inventory = inventory;
		this.transactions = new TransactionTemplate(transactionManager);
	}

	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public void run(long tenantId, long jobId) {
		var job = transactions.execute(status -> {
			if (jobs.claim(tenantId, jobId) == 0) {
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
		Integer resourceCount = null;
		try {
			var snapshots = inventory.readVmInstances(tenantId, job.cloudAccountId(), job.requestedByUserId());
			resourceCount = snapshots.size();
			transactions.executeWithoutResult(status -> {
				inventory.writeVmInstancesInTransaction(tenantId, job.cloudAccountId(), snapshots);
				if (jobs.succeed(tenantId, jobId, snapshots.size()) != 1) {
					throw new IllegalStateException("Sync job is no longer running");
				}
			});
		} catch (RuntimeException exception) {
			recordFailure(tenantId, jobId, resourceCount, exception);
		}
	}

	private void recordFailure(long tenantId, long jobId, Integer resourceCount, RuntimeException exception) {
		var failure = failureCode(exception);
		log.warn("Sync job failed tenantId={} jobId={} code={} exceptionType={}",
				tenantId, jobId, failure, exception.getClass().getSimpleName());
		transactions.executeWithoutResult(status -> {
			if (jobs.fail(tenantId, jobId, failure.name(), resourceCount) != 1) {
				log.warn("Could not mark sync job failed tenantId={} jobId={}", tenantId, jobId);
			}
		});
	}

	private static FailureCode failureCode(RuntimeException exception) {
		if (exception instanceof TenantAdminRequiredException) return FailureCode.REQUESTER_NOT_ADMIN;
		if (exception instanceof CloudAccountNotFoundException) return FailureCode.CLOUD_ACCOUNT_NOT_FOUND;
		if (exception instanceof CloudInstanceReadException) return FailureCode.CLOUD_READ_FAILED;
		return FailureCode.SYNC_EXECUTION_FAILED;
	}

	private enum FailureCode {
		REQUESTER_NOT_ADMIN, CLOUD_ACCOUNT_NOT_FOUND, CLOUD_READ_FAILED, SYNC_EXECUTION_FAILED
	}
}
