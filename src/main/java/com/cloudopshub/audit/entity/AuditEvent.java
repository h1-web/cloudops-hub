package com.cloudopshub.audit.entity;

import java.util.Objects;

public record AuditEvent(long tenantId, Action action, Long actorUserId, long targetId,
		Long requestedByUserId, int executionNumber, FailureReason reason) {

	public AuditEvent {
		Objects.requireNonNull(action);
		if (tenantId <= 0 || targetId <= 0) {
			throw new IllegalArgumentException("Audit tenant and target IDs must be positive");
		}
		if (action.actorType() == ActorType.USER ? actorUserId == null || actorUserId <= 0 : actorUserId != null) {
			throw new IllegalArgumentException("Audit actor ID does not match the actor type");
		}
		if (action.targetType() == TargetType.SYNC_JOB
				? requestedByUserId == null || requestedByUserId <= 0 : requestedByUserId != null) {
			throw new IllegalArgumentException("Audit requester does not match the target type");
		}
		if (action.numbered ? executionNumber <= 0 : executionNumber != 0) {
			throw new IllegalArgumentException("Audit execution number does not match the action");
		}
		if ((action.outcome() == Outcome.FAILED) != (reason != null)
				|| (action == Action.SYNC_EXECUTION_INTERRUPTED) != (reason == FailureReason.SYNC_EXECUTION_INTERRUPTED)) {
			throw new IllegalArgumentException("Audit failure reason does not match the action");
		}
		if (action == Action.SYNC_JOB_CREATED && !actorUserId.equals(requestedByUserId)) {
			throw new IllegalArgumentException("Audit job creator must match the requester");
		}
	}

	public static AuditEvent cloudAccountRegistered(long tenantId, long callerId, long accountId) {
		return new AuditEvent(tenantId, Action.CLOUD_ACCOUNT_REGISTERED, callerId, accountId, null, 0, null);
	}

	public static AuditEvent tenantCreated(long tenantId, long creatorId) {
		return new AuditEvent(tenantId, Action.TENANT_CREATED, creatorId, tenantId, null, 0, null);
	}

	public static AuditEvent tenantMemberAdded(long tenantId, long callerId, long memberId) {
		return new AuditEvent(tenantId, Action.TENANT_MEMBER_ADDED, callerId, memberId, null, 0, null);
	}

	public static AuditEvent syncJobCreated(long tenantId, long jobId, long requesterId) {
		return new AuditEvent(tenantId, Action.SYNC_JOB_CREATED, requesterId, jobId, requesterId, 0, null);
	}

	public static AuditEvent syncJobRetried(long tenantId, long jobId, long callerId, long requesterId, int number) {
		return new AuditEvent(tenantId, Action.SYNC_JOB_RETRIED, callerId, jobId, requesterId, number, null);
	}

	public static AuditEvent syncExecutionSucceeded(long tenantId, long jobId, long requesterId, int number) {
		return new AuditEvent(tenantId, Action.SYNC_EXECUTION_SUCCEEDED, null, jobId, requesterId, number, null);
	}

	public static AuditEvent syncExecutionFailed(long tenantId, long jobId, long requesterId, int number,
			FailureReason reason) {
		return new AuditEvent(tenantId, Action.SYNC_EXECUTION_FAILED, null, jobId, requesterId, number, reason);
	}

	public static AuditEvent syncExecutionInterrupted(long tenantId, long jobId, long requesterId, int number) {
		return new AuditEvent(tenantId, Action.SYNC_EXECUTION_INTERRUPTED, null, jobId, requesterId, number,
				FailureReason.SYNC_EXECUTION_INTERRUPTED);
	}

	public enum Action {
		CLOUD_ACCOUNT_REGISTERED(ActorType.USER, TargetType.CLOUD_ACCOUNT, Outcome.SUCCEEDED, false),
		SYNC_JOB_CREATED(ActorType.USER, TargetType.SYNC_JOB, Outcome.SUCCEEDED, false),
		SYNC_JOB_RETRIED(ActorType.USER, TargetType.SYNC_JOB, Outcome.SUCCEEDED, true),
		SYNC_EXECUTION_SUCCEEDED(ActorType.SYSTEM, TargetType.SYNC_JOB, Outcome.SUCCEEDED, true),
		SYNC_EXECUTION_FAILED(ActorType.SYSTEM, TargetType.SYNC_JOB, Outcome.FAILED, true),
		SYNC_EXECUTION_INTERRUPTED(ActorType.SYSTEM, TargetType.SYNC_JOB, Outcome.FAILED, true),
		TENANT_CREATED(ActorType.USER, TargetType.TENANT, Outcome.SUCCEEDED, false),
		TENANT_MEMBER_ADDED(ActorType.USER, TargetType.TENANT_MEMBER, Outcome.SUCCEEDED, false);

		private final ActorType actorType;
		private final TargetType targetType;
		private final Outcome outcome;
		private final boolean numbered;

		Action(ActorType actorType, TargetType targetType, Outcome outcome, boolean numbered) {
			this.actorType = actorType;
			this.targetType = targetType;
			this.outcome = outcome;
			this.numbered = numbered;
		}

		public ActorType actorType() {
			return actorType;
		}

		public TargetType targetType() {
			return targetType;
		}

		public Outcome outcome() {
			return outcome;
		}
	}

	public enum ActorType { USER, SYSTEM }
	public enum TargetType { CLOUD_ACCOUNT, SYNC_JOB, TENANT, TENANT_MEMBER }
	public enum Outcome { SUCCEEDED, FAILED }

	public enum FailureReason {
		REQUESTER_NOT_ADMIN, CLOUD_ACCOUNT_NOT_FOUND, CLOUD_READ_FAILED,
		SYNC_EXECUTION_FAILED, SYNC_EXECUTION_INTERRUPTED
	}
}
