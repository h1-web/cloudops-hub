package com.cloudopshub.audit.dto;

import java.util.List;

import com.cloudopshub.audit.service.AuditLogQueryService.AuditLogPage;

public record AuditLogPageResponse(List<AuditLogItemResponse> items, String nextCursor) {
	public static AuditLogPageResponse from(AuditLogPage page) {
		return new AuditLogPageResponse(page.items().stream().map(AuditLogItemResponse::from).toList(),
				page.nextId() == null ? null : page.nextId().toString());
	}
}
