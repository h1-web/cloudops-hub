package com.cloudopshub.sync.service;

import java.util.List;

import com.cloudopshub.audit.entity.AuditEvent;
import com.cloudopshub.audit.service.AuditLogWriter;
import com.cloudopshub.cloudaccount.service.CloudAccountNotFoundException;
import com.cloudopshub.cloudaccount.service.CloudAccountService;
import com.cloudopshub.common.observability.SyncMetrics;
import com.cloudopshub.common.persistence.MySqlDuplicateKey;
import com.cloudopshub.sync.mapper.SyncJobMapper;
import com.cloudopshub.sync.mapper.SyncJobMapper.SyncJobResultRow;
import com.cloudopshub.sync.mapper.SyncJobMapper.SyncJobRow;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SyncJobService {
	private final TenantMemberService members;
	private final CloudAccountService accounts;
	private final SyncJobMapper jobs;
	private final AuditLogWriter audit;
	private final SyncMetrics metrics;

	public SyncJobService(TenantMemberService members, CloudAccountService accounts, SyncJobMapper jobs,
			AuditLogWriter audit, SyncMetrics metrics) {
		this.members = members;
		this.accounts = accounts;
		this.jobs = jobs;
		this.audit = audit;
		this.metrics = metrics;
	}

	@Transactional
	public Submission submit(long tenantId, long cloudAccountId, long userId, String key) {
		members.requireTenantAdmin(tenantId, userId);
		accounts.findAccountReference(tenantId, cloudAccountId).orElseThrow(CloudAccountNotFoundException::new);

		boolean created = true;
		try {
			jobs.insertPending(tenantId, cloudAccountId, userId, key);
		} catch (DuplicateKeyException exception) {
			if (!MySqlDuplicateKey.matches(exception, "uk_sync_job_request")) {
				throw exception;
			}
			created = false;
		}
		SyncJobRow job = jobs.selectByRequestForShare(tenantId, cloudAccountId, userId, key);
		if (job == null) {
			throw new IllegalStateException("Sync job missing after submission");
		}
		if (created) {
			audit.append(AuditEvent.syncJobCreated(tenantId, job.id(), job.requestedByUserId()));
		}
		return new Submission(job, created);
	}

	public record Submission(SyncJobRow job, boolean created) {
	}

	@Transactional(readOnly = true)
	public List<SyncJobResultRow> listRecent(long tenantId, long userId, int limit) {
		members.requireMemberRole(tenantId, userId);
		return jobs.listRecent(tenantId, limit);
	}

	@Transactional
	public RetryResult retry(long tenantId, long jobId, long userId, int executionNumber) {
		members.requireTenantAdmin(tenantId, userId);
		if (jobs.requeue(tenantId, jobId, executionNumber, SyncJobRetryPolicy.MAX_EXECUTIONS,
				SyncJobRetryPolicy.RETRYABLE_FAILURES) == 1) {
			long requesterId = jobs.findRequesterUserId(tenantId, jobId);
			audit.append(AuditEvent.syncJobRetried(tenantId, jobId, userId, requesterId, executionNumber));
			metrics.retryQueued();
			return RetryResult.QUEUED;
		}
		return jobs.existsInTenant(tenantId, jobId) ? RetryResult.CONFLICT : RetryResult.NOT_FOUND;
	}

	public enum RetryResult {
		QUEUED, CONFLICT, NOT_FOUND
	}
}
