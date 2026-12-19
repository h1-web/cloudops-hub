package com.cloudopshub.sync.service;

import java.util.List;

import com.cloudopshub.audit.entity.AuditEvent;
import com.cloudopshub.audit.entity.AuditEvent.FailureReason;
import com.cloudopshub.audit.service.AuditLogWriter;
import com.cloudopshub.audit.service.AuditWriteException;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException.Reason;
import com.cloudopshub.common.observability.SyncMetrics;
import com.cloudopshub.inventory.service.CloudResourceImportService;
import com.cloudopshub.sync.mapper.SyncJobMapper;
import com.cloudopshub.sync.mapper.SyncJobMapper.ClaimedJob;
import com.cloudopshub.sync.mapper.SyncJobMapper.ExpiredJob;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.SimpleTransactionStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SyncJobRunnerTest {
	private static final long TENANT = 11;
	private static final long JOB = 22;
	private static final long ACCOUNT = 33;
	private static final long REQUESTER = 44;
	private final SyncJobMapper jobs = mock(SyncJobMapper.class);
	private final CloudResourceImportService inventory = mock(CloudResourceImportService.class);
	private final AuditLogWriter audit = mock(AuditLogWriter.class);
	private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
	private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
	private final SyncJobRunner runner = new SyncJobRunner(jobs, inventory, audit,
			new SyncMetrics(registry), transactions, 120);

	@BeforeEach
	void transactionsHaveIndependentStatuses() {
		when(transactions.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
	}

	@Test
	void successAuditsAfterTheResourceAndTerminalWrites() {
		claim();
		when(jobs.succeed(TENANT, JOB, 1, 0)).thenReturn(1);

		runner.run(TENANT, JOB);

		var order = inOrder(inventory, jobs, audit);
		order.verify(inventory).writeVmInstancesInTransaction(TENANT, ACCOUNT, List.of());
		order.verify(jobs).succeed(TENANT, JOB, 1, 0);
		order.verify(audit).append(AuditEvent.syncExecutionSucceeded(TENANT, JOB, REQUESTER, 1));
		verify(transactions, times(2)).commit(any());
		org.assertj.core.api.Assertions.assertThat(
				registry.get("cloudops.sync.jobs.executed").tag("outcome", "SUCCEEDED").counter().count())
				.isEqualTo(1.0);
		org.assertj.core.api.Assertions.assertThat(registry.get("cloudops.sync.jobs.claimed").counter().count())
				.isEqualTo(1.0);
	}

	@Test
	void readFailureAuditsAfterWritingTheFailureState() {
		claim();
		readFails();
		when(jobs.fail(TENANT, JOB, 1, "CLOUD_READ_FAILED", null)).thenReturn(1);

		runner.run(TENANT, JOB);

		var order = inOrder(jobs, audit);
		order.verify(jobs).fail(TENANT, JOB, 1, "CLOUD_READ_FAILED", null);
		order.verify(audit).append(AuditEvent.syncExecutionFailed(TENANT, JOB, REQUESTER, 1, FailureReason.CLOUD_READ_FAILED));
		verify(transactions, times(2)).commit(any());
	}

	@Test
	void auditFailureRollsBackWithoutAttemptingAnOrdinaryFailureTransition() {
		claim();
		when(jobs.succeed(TENANT, JOB, 1, 0)).thenReturn(1);
		var failure = new AuditWriteException(new IllegalStateException());
		doThrow(failure).when(audit).append(AuditEvent.syncExecutionSucceeded(TENANT, JOB, REQUESTER, 1));

		assertThatThrownBy(() -> runner.run(TENANT, JOB)).isSameAs(failure);

		verify(transactions).commit(any());
		verify(transactions).rollback(any());
		verify(jobs, never()).fail(anyLong(), anyLong(), anyInt(), anyString(), any());
	}

	@Test
	void uncertainCommitDoesNotAttemptAnAdditionalFailureTransitionOrAudit() {
		claim();
		when(jobs.succeed(TENANT, JOB, 1, 0)).thenReturn(1);
		var failure = new TransactionSystemException("Commit result unavailable");
		doNothing().doThrow(failure).when(transactions).commit(any());

		assertThatThrownBy(() -> runner.run(TENANT, JOB)).isSameAs(failure);

		verify(transactions, times(2)).commit(any());
		verify(jobs, never()).fail(anyLong(), anyLong(), anyInt(), anyString(), any());
		verify(audit).append(AuditEvent.syncExecutionSucceeded(TENANT, JOB, REQUESTER, 1));
		org.mockito.Mockito.verifyNoMoreInteractions(audit);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void lateExecutionWithoutAWinningTerminalUpdateDoesNotAudit(boolean readFails) {
		claim();
		if (readFails) {
			readFails();
		}

		runner.run(TENANT, JOB);

		verifyNoInteractions(audit);
	}

	@Test
	void failedRecoveryCandidateDoesNotBlockTheNextCandidateOrAuditAStaleCandidate() {
		var first = new ExpiredJob(TENANT, JOB, 1, REQUESTER);
		var next = new ExpiredJob(TENANT, 23, 1, REQUESTER);
		var stale = new ExpiredJob(TENANT, 24, 1, REQUESTER);
		when(jobs.findExpired(20)).thenReturn(List.of(first, next, stale));
		when(jobs.expire(TENANT, JOB, 1, "SYNC_EXECUTION_INTERRUPTED")).thenReturn(1);
		when(jobs.expire(TENANT, 23, 1, "SYNC_EXECUTION_INTERRUPTED")).thenReturn(1);
		doThrow(new AuditWriteException(new IllegalStateException()))
				.when(audit).append(AuditEvent.syncExecutionInterrupted(TENANT, JOB, REQUESTER, 1));

		runner.recoverExpired();

		verify(transactions).rollback(any());
		verify(transactions, times(2)).commit(any());
		verify(audit).append(AuditEvent.syncExecutionInterrupted(TENANT, 23, REQUESTER, 1));
		verify(audit, never()).append(AuditEvent.syncExecutionInterrupted(TENANT, 24, REQUESTER, 1));
	}

	private void claim() {
		when(jobs.claim(TENANT, JOB, 120)).thenReturn(1);
		when(jobs.findClaimed(TENANT, JOB)).thenReturn(new ClaimedJob(ACCOUNT, REQUESTER, 1));
		when(jobs.lockRunningExecution(TENANT, JOB, 1)).thenReturn(JOB);
	}

	private void readFails() {
		when(inventory.readVmInstances(TENANT, ACCOUNT, REQUESTER))
				.thenThrow(new CloudInstanceReadException(Reason.MOCK_FAILURE, "fixture read failure"));
	}
}
