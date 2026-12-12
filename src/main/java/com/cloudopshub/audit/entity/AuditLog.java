package com.cloudopshub.audit.entity;

import com.cloudopshub.audit.entity.AuditEvent.Action;
import com.cloudopshub.audit.entity.AuditEvent.ActorType;
import com.cloudopshub.audit.entity.AuditEvent.FailureReason;
import com.cloudopshub.audit.entity.AuditEvent.Outcome;
import com.cloudopshub.audit.entity.AuditEvent.TargetType;

/** Insert fields; MySQL generates the ID and UTC timestamp. */
public record AuditLog(long tenantId, ActorType actorType, Long actorUserId, Action action,
		TargetType targetType, long targetId, Outcome outcome, FailureReason reasonCode,
		Long requestedByUserId, int executionNumber) {

	public static AuditLog from(AuditEvent event) {
		var action = event.action();
		return new AuditLog(event.tenantId(), action.actorType(), event.actorUserId(), action, action.targetType(),
				event.targetId(), action.outcome(), event.reason(), event.requestedByUserId(), event.executionNumber());
	}
}
