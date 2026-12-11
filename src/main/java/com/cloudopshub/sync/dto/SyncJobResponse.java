package com.cloudopshub.sync.dto;

import java.time.ZoneOffset;

import com.cloudopshub.sync.mapper.SyncJobMapper.SyncJobRow;

public record SyncJobResponse(String syncJobId, String tenantId, String cloudAccountId, String requestedByUserId,
		String status, String createdAt) {
	public static SyncJobResponse from(SyncJobRow job) {
		return new SyncJobResponse(Long.toString(job.id()), Long.toString(job.tenantId()),
				Long.toString(job.cloudAccountId()), Long.toString(job.requestedByUserId()), job.status(),
				job.createdAt().toInstant(ZoneOffset.UTC).toString());
	}
}
