package com.cloudopshub.audit.dto;

import java.time.ZoneOffset;

import com.cloudopshub.audit.mapper.AuditLogMapper.AuditLogRow;

public record AuditLogItemResponse(String auditLogId, String tenantId, String occurredAt, String actorType,
		String actorUserId, String action, String targetType, String targetId, String requestedByUserId,
		Integer executionNumber, String outcome, String reasonCode) {

	static AuditLogItemResponse from(AuditLogRow row) {
		return new AuditLogItemResponse(Long.toString(row.id()), Long.toString(row.tenantId()),
				row.occurredAt().toInstant(ZoneOffset.UTC).toString(), row.actorType().name(),
				row.actorUserId() == null ? null : row.actorUserId().toString(), row.action().name(),
				row.targetType().name(), Long.toString(row.targetId()),
				row.requestedByUserId() == null ? null : row.requestedByUserId().toString(),
				row.executionNumber() == 0 ? null : row.executionNumber(), row.outcome().name(),
				row.reasonCode() == null ? null : row.reasonCode().name());
	}
}
