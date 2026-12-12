package com.cloudopshub.sync.service;

import java.util.List;

public final class SyncJobRetryPolicy {
	static final int MAX_EXECUTIONS = 3;
	static final String INTERRUPTED = "SYNC_EXECUTION_INTERRUPTED";
	static final String READ_FAILED = "CLOUD_READ_FAILED";
	static final String EXECUTION_FAILED = "SYNC_EXECUTION_FAILED";
	static final List<String> RETRYABLE_FAILURES = List.of(INTERRUPTED, READ_FAILED, EXECUTION_FAILED);

	private SyncJobRetryPolicy() {
	}

	public static boolean canRetry(String status, String failureCode, int executionNumber) {
		return "FAILED".equals(status) && failureCode != null && executionNumber < MAX_EXECUTIONS
				&& RETRYABLE_FAILURES.contains(failureCode);
	}
}
