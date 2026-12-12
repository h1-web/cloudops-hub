package com.cloudopshub.audit.controller;

import com.cloudopshub.audit.dto.AuditLogPageResponse;
import com.cloudopshub.audit.service.AuditLogQueryService;
import com.cloudopshub.identity.security.PlatformUserDetails;
import com.cloudopshub.tenant.service.TenantAdminRequiredException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static com.cloudopshub.common.web.ApiQueryParameters.parseId;
import static com.cloudopshub.common.web.ApiQueryParameters.parseLimit;

@RestController
public class AuditLogController {
	private final AuditLogQueryService auditLogs;

	public AuditLogController(AuditLogQueryService auditLogs) {
		this.auditLogs = auditLogs;
	}

	@GetMapping("/api/v1/tenants/{tenantId}/audit-logs")
	public ResponseEntity<?> list(@PathVariable("tenantId") String tenantId,
			@RequestParam(name = "beforeId", required = false) String beforeId,
			@RequestParam(name = "limit", required = false) String limit, Authentication authentication) {
		var caller = PlatformUserDetails.authenticatedUser(authentication).orElse(null);
		if (caller == null) {
			return error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "需要已认证的调用方身份");
		}
		Long tenant = parseId(tenantId);
		if (tenant == null) {
			return error(HttpStatus.BAD_REQUEST, "INVALID_TENANT_ID", "租户 ID 必须是有效的正整数");
		}
		Long cursor = parseId(beforeId);
		int pageSize = parseLimit(limit);
		if ((beforeId != null && cursor == null) || pageSize == 0) {
			return error(HttpStatus.BAD_REQUEST, "INVALID_QUERY_PARAMETERS", "审计记录分页参数无效");
		}

		var page = auditLogs.list(tenant, caller.userId(), cursor, pageSize);
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(AuditLogPageResponse.from(page));
	}

	@ExceptionHandler(TenantAdminRequiredException.class)
	ResponseEntity<ApiError> adminRequired() {
		return error(HttpStatus.FORBIDDEN, "TENANT_ADMIN_REQUIRED", "需要目标企业的管理员权限");
	}

	private static ResponseEntity<ApiError> error(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new ApiError(code, message));
	}

	private record ApiError(String code, String message) {
	}
}
