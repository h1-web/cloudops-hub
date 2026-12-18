package com.cloudopshub.sync.controller;

import java.util.regex.Pattern;

import com.cloudopshub.common.web.ApiErrorResponse;
import com.cloudopshub.common.web.ApiResponses;
import com.cloudopshub.cloudaccount.service.CloudAccountNotFoundException;
import com.cloudopshub.identity.security.PlatformUserDetails;
import com.cloudopshub.sync.dto.RetrySyncJobRequest;
import com.cloudopshub.sync.dto.SyncJobListResponse;
import com.cloudopshub.sync.dto.SyncJobResponse;
import com.cloudopshub.sync.service.SyncJobService;
import com.cloudopshub.tenant.service.TenantAdminRequiredException;
import com.cloudopshub.tenant.service.TenantMembershipRequiredException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static com.cloudopshub.common.web.ApiQueryParameters.parseId;
import static com.cloudopshub.common.web.ApiQueryParameters.parseLimit;

@RestController
public class SyncJobController {
	private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9_-]{1,64}");
	private final SyncJobService jobs;

	public SyncJobController(SyncJobService jobs) {
		this.jobs = jobs;
	}

	@PostMapping("/api/v1/tenants/{tenantId}/cloud-accounts/{cloudAccountId}/sync-jobs")
	public ResponseEntity<?> submit(@PathVariable("tenantId") String tenantId,
			@PathVariable("cloudAccountId") String cloudAccountId, @RequestHeader HttpHeaders headers,
			Authentication authentication) {
		var caller = PlatformUserDetails.authenticatedUser(authentication).orElse(null);
		if (caller == null) {
			return error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "需要已认证的调用方身份");
		}
		Long tenant = parseId(tenantId);
		if (tenant == null) {
			return error(HttpStatus.BAD_REQUEST, "INVALID_TENANT_ID", "租户 ID 必须是有效的正整数");
		}
		Long account = parseId(cloudAccountId);
		if (account == null) {
			return error(HttpStatus.BAD_REQUEST, "INVALID_CLOUD_ACCOUNT_ID", "云账号 ID 必须是有效的正整数");
		}
		var keys = headers.get("Idempotency-Key");
		if (keys == null || keys.size() != 1 || !IDEMPOTENCY_KEY.matcher(keys.get(0)).matches()) {
			return error(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY", "请提供有效的 Idempotency-Key 请求头");
		}
		var submission = jobs.submit(tenant, account, caller.userId(), keys.get(0));
		HttpStatus status = submission.created() ? HttpStatus.CREATED : HttpStatus.OK;
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(SyncJobResponse.from(submission.job()));
	}

	@GetMapping("/api/v1/tenants/{tenantId}/sync-jobs")
	public ResponseEntity<?> list(@PathVariable("tenantId") String tenantId,
			@RequestParam(name = "limit", required = false) String limit, Authentication authentication) {
		var caller = PlatformUserDetails.authenticatedUser(authentication).orElse(null);
		if (caller == null) {
			return error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "需要已认证的调用方身份");
		}
		Long tenant = parseId(tenantId);
		if (tenant == null) {
			return error(HttpStatus.BAD_REQUEST, "INVALID_TENANT_ID", "租户 ID 必须是有效的正整数");
		}
		int pageSize = parseLimit(limit);
		if (pageSize == 0) {
			return error(HttpStatus.BAD_REQUEST, "INVALID_QUERY_PARAMETERS", "同步任务列表分页参数无效");
		}
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(SyncJobListResponse.from(jobs.listRecent(tenant, caller.userId(), pageSize)));
	}

	@PostMapping("/api/v1/tenants/{tenantId}/sync-jobs/{syncJobId}/retry")
	public ResponseEntity<?> retry(@PathVariable("tenantId") String tenantId, @PathVariable("syncJobId") String syncJobId,
			@RequestBody(required = false) RetrySyncJobRequest request, Authentication authentication) {
		var caller = PlatformUserDetails.authenticatedUser(authentication).orElse(null);
		if (caller == null) {
			return error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "需要已认证的调用方身份");
		}
		Long tenant = parseId(tenantId);
		if (tenant == null) {
			return error(HttpStatus.BAD_REQUEST, "INVALID_TENANT_ID", "租户 ID 必须是有效的正整数");
		}
		Long job = parseId(syncJobId);
		if (job == null) {
			return error(HttpStatus.BAD_REQUEST, "INVALID_SYNC_JOB_ID", "同步任务 ID 必须是有效的正整数");
		}
		if (request == null || request.executionNumber() <= 0) {
			return invalidRetryRequest();
		}
		return switch (jobs.retry(tenant, job, caller.userId(), request.executionNumber())) {
			case QUEUED -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
					.body(new RetryResponse(Long.toString(job), request.executionNumber(), "PENDING"));
			case NOT_FOUND -> error(HttpStatus.NOT_FOUND, "SYNC_JOB_NOT_FOUND", "同步任务不存在");
			case CONFLICT -> error(HttpStatus.CONFLICT, "SYNC_JOB_NOT_RETRYABLE", "同步任务当前不可重试，请刷新列表");
		};
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<ApiErrorResponse> invalidRetryRequest() {
		return error(HttpStatus.BAD_REQUEST, "INVALID_SYNC_JOB_EXECUTION_NUMBER", "执行编号必须是正整数");
	}

	@ExceptionHandler(TenantMembershipRequiredException.class)
	ResponseEntity<ApiErrorResponse> membershipRequired() {
		return error(HttpStatus.FORBIDDEN, "TENANT_MEMBERSHIP_REQUIRED", "无权访问目标租户");
	}

	@ExceptionHandler(TenantAdminRequiredException.class)
	ResponseEntity<ApiErrorResponse> adminRequired() {
		return error(HttpStatus.FORBIDDEN, "TENANT_ADMIN_REQUIRED", "需要目标企业的管理员权限");
	}

	@ExceptionHandler(CloudAccountNotFoundException.class)
	ResponseEntity<ApiErrorResponse> accountNotFound() {
		return error(HttpStatus.NOT_FOUND, "CLOUD_ACCOUNT_NOT_FOUND", "云账号不存在");
	}

	private static ResponseEntity<ApiErrorResponse> error(HttpStatus status, String code, String message) {
		return ApiResponses.error(status, code, message);
	}


	private record RetryResponse(String syncJobId, int executionNumber, String status) {
	}
}
