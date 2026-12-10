package com.cloudopshub.cloudaccount.controller;

import java.util.regex.Pattern;

import com.cloudopshub.cloudaccount.dto.CloudAccountPageResponse;
import com.cloudopshub.cloudaccount.dto.CloudAccountResponse;
import com.cloudopshub.cloudaccount.dto.RegisterCloudAccountRequest;
import com.cloudopshub.cloudaccount.service.CloudAccountAlreadyExistsException;
import com.cloudopshub.cloudaccount.service.CloudAccountService;
import com.cloudopshub.identity.security.PlatformUserDetails;
import com.cloudopshub.tenant.service.TenantAdminRequiredException;
import com.cloudopshub.tenant.service.TenantMembershipRequiredException;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/cloud-accounts")
public class CloudAccountController {
	private static final Pattern POSITIVE_ID = Pattern.compile("[1-9][0-9]{0,18}");
	private static final Pattern ASCII_DIGITS = Pattern.compile("[0-9]+");
	private static final int DEFAULT_LIMIT = 20;
	private static final int MAX_LIMIT = 100;
	private final CloudAccountService cloudAccountService;

	public CloudAccountController(CloudAccountService cloudAccountService) {
		this.cloudAccountService = cloudAccountService;
	}

	@PostMapping
	public ResponseEntity<?> register(@PathVariable("tenantId") String tenantId,
			@Valid @RequestBody RegisterCloudAccountRequest input, Authentication authentication) {
		var caller = PlatformUserDetails.authenticatedUser(authentication).orElse(null);
		if (caller == null) {
			return authenticationRequired();
		}
		Long tenant = parseId(tenantId);
		if (tenant == null) {
			return invalidTenantId();
		}
		var account = cloudAccountService.registerMockAccount(tenant, caller.userId(), input.externalAccountId(), input.displayName());
		return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
				.body(CloudAccountResponse.from(account));
	}

	@GetMapping
	public ResponseEntity<?> list(@PathVariable("tenantId") String tenantId,
			@RequestParam(name = "limit", required = false) String limit,
			@RequestParam(name = "beforeId", required = false) String beforeId, Authentication authentication) {
		var caller = PlatformUserDetails.authenticatedUser(authentication).orElse(null);
		if (caller == null) {
			return authenticationRequired();
		}
		Long tenant = parseId(tenantId);
		if (tenant == null) {
			return invalidTenantId();
		}
		int pageSize = parseLimit(limit);
		Long cursor = parseId(beforeId);
		if (pageSize == 0 || (beforeId != null && cursor == null)) {
			return error(HttpStatus.BAD_REQUEST, "INVALID_QUERY_PARAMETERS", "分页参数无效");
		}

		var page = cloudAccountService.list(tenant, caller.userId(), cursor, pageSize);
		var items = page.items().stream().map(CloudAccountResponse::from).toList();
		String nextCursor = page.nextId() == null ? null : Long.toString(page.nextId());
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new CloudAccountPageResponse(items, nextCursor));
	}

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
			HttpMediaTypeNotSupportedException.class})
	ResponseEntity<ApiError> invalidAccountInput() {
		return error(HttpStatus.BAD_REQUEST, "INVALID_CLOUD_ACCOUNT_INPUT", "请提供有效的模拟云账号信息");
	}

	@ExceptionHandler(TenantAdminRequiredException.class)
	ResponseEntity<ApiError> adminRequired() {
		return error(HttpStatus.FORBIDDEN, "TENANT_ADMIN_REQUIRED", "需要目标企业的管理员权限");
	}

	@ExceptionHandler(TenantMembershipRequiredException.class)
	ResponseEntity<ApiError> membershipRequired() {
		return error(HttpStatus.FORBIDDEN, "TENANT_MEMBERSHIP_REQUIRED", "无权访问目标租户");
	}

	@ExceptionHandler(CloudAccountAlreadyExistsException.class)
	ResponseEntity<ApiError> alreadyExists() {
		return error(HttpStatus.CONFLICT, "CLOUD_ACCOUNT_ALREADY_EXISTS", "该云账号已登记");
	}

	private static Long parseId(String value) {
		if (value == null || !POSITIVE_ID.matcher(value).matches()) {
			return null;
		}
		try {
			return Long.parseLong(value);
		} catch (NumberFormatException exception) {
			return null;
		}
	}

	private static int parseLimit(String value) {
		if (value == null) {
			return DEFAULT_LIMIT;
		}
		if (!ASCII_DIGITS.matcher(value).matches()) {
			return 0;
		}
		try {
			int limit = Integer.parseInt(value);
			return limit >= 1 && limit <= MAX_LIMIT ? limit : 0;
		} catch (NumberFormatException exception) {
			return 0;
		}
	}

	private static ResponseEntity<ApiError> authenticationRequired() {
		return error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "需要已认证的调用方身份");
	}

	private static ResponseEntity<ApiError> invalidTenantId() {
		return error(HttpStatus.BAD_REQUEST, "INVALID_TENANT_ID", "租户 ID 必须是有效的正整数");
	}

	private static ResponseEntity<ApiError> error(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new ApiError(code, message));
	}

	private record ApiError(String code, String message) {
	}
}
