package com.cloudopshub.audit.controller;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import com.cloudopshub.audit.dto.AuditLogPageResponse;
import com.cloudopshub.audit.entity.AuditEvent.Action;
import com.cloudopshub.audit.entity.AuditEvent.Outcome;
import com.cloudopshub.audit.entity.AuditEvent.TargetType;
import com.cloudopshub.audit.service.AuditLogQueryService;
import com.cloudopshub.audit.service.AuditLogQueryService.AuditLogFilter;
import com.cloudopshub.common.web.ApiErrorResponse;
import com.cloudopshub.common.web.ApiResponses;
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
			@RequestParam(name = "limit", required = false) String limit,
			@RequestParam(name = "action", required = false) String action,
			@RequestParam(name = "outcome", required = false) String outcome,
			@RequestParam(name = "targetType", required = false) String targetType,
			@RequestParam(name = "occurredFrom", required = false) String occurredFrom,
			@RequestParam(name = "occurredTo", required = false) String occurredTo,
			Authentication authentication) {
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

		Action parsedAction;
		Outcome parsedOutcome;
		TargetType parsedTargetType;
		LocalDateTime parsedFrom;
		LocalDateTime parsedTo;
		try {
			parsedAction = parseEnum(Action.class, action);
			parsedOutcome = parseEnum(Outcome.class, outcome);
			parsedTargetType = parseEnum(TargetType.class, targetType);
		} catch (IllegalArgumentException exception) {
			return invalidFilter();
		}
		try {
			parsedFrom = parseInstant(occurredFrom);
			parsedTo = parseInstant(occurredTo);
		} catch (java.time.format.DateTimeParseException exception) {
			return invalidFilter();
		}
		if (parsedFrom != null && parsedTo != null && parsedFrom.isAfter(parsedTo)) {
			return invalidFilter();
		}
		var filter = new AuditLogFilter(parsedAction, parsedOutcome, parsedTargetType, parsedFrom, parsedTo);

		var page = auditLogs.list(tenant, caller.userId(), cursor, pageSize, filter);
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(AuditLogPageResponse.from(page));
	}

	private static <T extends Enum<T>> T parseEnum(Class<T> type, String value) {
		if (value == null) {
			return null;
		}
		if (value.isBlank()) {
			throw new IllegalArgumentException("Blank enum value");
		}
		return Enum.valueOf(type, value);
	}

	private static LocalDateTime parseInstant(String value) {
		if (value == null) {
			return null;
		}
		Instant instant = Instant.parse(value);
		return LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
	}

	@ExceptionHandler(TenantAdminRequiredException.class)
	ResponseEntity<ApiErrorResponse> adminRequired() {
		return error(HttpStatus.FORBIDDEN, "TENANT_ADMIN_REQUIRED", "需要目标企业的管理员权限");
	}

	private static ResponseEntity<ApiErrorResponse> invalidFilter() {
		return error(HttpStatus.BAD_REQUEST, "INVALID_QUERY_PARAMETERS", "审计记录筛选参数无效");
	}

	private static ResponseEntity<ApiErrorResponse> error(HttpStatus status, String code, String message) {
		return ApiResponses.error(status, code, message);
	}
}
