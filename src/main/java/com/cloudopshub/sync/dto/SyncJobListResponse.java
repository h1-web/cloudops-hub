package com.cloudopshub.sync.dto;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import com.cloudopshub.sync.mapper.SyncJobMapper.SyncJobResultRow;
import com.cloudopshub.sync.service.SyncJobRetryPolicy;

public record SyncJobListResponse(List<Item> items) {
	public static SyncJobListResponse from(List<SyncJobResultRow> rows) {
		return new SyncJobListResponse(rows.stream().map(row -> new Item(Long.toString(row.id()),
				Long.toString(row.tenantId()), Long.toString(row.cloudAccountId()), Long.toString(row.requestedByUserId()),
				row.status(), utc(row.createdAt()), utc(row.startedAt()), utc(row.finishedAt()), row.resourceCount(),
				row.failureCode(), row.executionNumber(),
				SyncJobRetryPolicy.canRetry(row.status(), row.failureCode(), row.executionNumber()))).toList());
	}

	private static String utc(LocalDateTime time) {
		return time == null ? null : time.toInstant(ZoneOffset.UTC).toString();
	}

	public record Item(String syncJobId, String tenantId, String cloudAccountId, String requestedByUserId, String status,
			String createdAt, String startedAt, String finishedAt, Integer resourceCount, String failureCode,
			int executionNumber, boolean retryable) {
	}
}
