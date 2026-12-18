package com.cloudopshub.tenant.controller;

import com.cloudopshub.common.web.ApiErrorResponse;
import com.cloudopshub.common.web.ApiResponses;
import com.cloudopshub.identity.security.PlatformUserDetails;
import com.cloudopshub.identity.security.PlatformUserPrincipal;
import com.cloudopshub.tenant.dto.AddTenantMemberRequest;
import com.cloudopshub.tenant.dto.AddTenantMemberResponse;
import com.cloudopshub.tenant.dto.MyTenantRoleResponse;
import com.cloudopshub.tenant.dto.MyTenantsResponse;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.service.TargetPlatformUserNotFoundException;
import com.cloudopshub.tenant.service.TenantAdminRequiredException;
import com.cloudopshub.tenant.service.TenantMemberAlreadyExistsException;
import com.cloudopshub.tenant.service.TenantMemberService;
import com.cloudopshub.tenant.service.TenantMembershipRequiredException;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import static com.cloudopshub.common.web.ApiQueryParameters.parseId;

@RestController
public class TenantMemberController {

	private final TenantMemberService tenantMemberService;

	public TenantMemberController(TenantMemberService tenantMemberService) {
		this.tenantMemberService = tenantMemberService;
	}

	@GetMapping("/api/v1/auth/me/tenants")
	public ResponseEntity<?> getMyTenants(Authentication authentication) {
		PlatformUserPrincipal caller = authenticatedCaller(authentication);
		if (caller == null) {
			return authenticationRequired();
		}
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(MyTenantsResponse.from(tenantMemberService.findTenantsForUser(caller.userId())));
	}

	@GetMapping("/api/v1/tenants/{tenantId}/members/me")
	public ResponseEntity<?> getMyRole(@PathVariable("tenantId") String tenantId, Authentication authentication) {
		PlatformUserPrincipal caller = authenticatedCaller(authentication);
		if (caller == null) {
			return authenticationRequired();
		}

		Long targetTenantId = parseId(tenantId);
		if (targetTenantId == null) {
			return invalidTenantId();
		}

		TenantRole role = tenantMemberService.requireMemberRole(targetTenantId, caller.userId());
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(new MyTenantRoleResponse(targetTenantId, role));
	}

	@PostMapping("/api/v1/tenants/{tenantId}/members")
	public ResponseEntity<?> addMember(@PathVariable("tenantId") String tenantId,
			@Valid @RequestBody AddTenantMemberRequest input, Authentication authentication) {
		PlatformUserPrincipal caller = authenticatedCaller(authentication);
		if (caller == null) {
			return authenticationRequired();
		}
		Long targetTenantId = parseId(tenantId);
		if (targetTenantId == null) {
			return invalidTenantId();
		}
		var added = tenantMemberService.addExistingUser(targetTenantId, caller.userId(), input.username());
		return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
				.body(new AddTenantMemberResponse(Long.toString(targetTenantId), added.username(), added.role()));
	}

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
	ResponseEntity<ApiErrorResponse> invalidMemberInput() {
		return error(HttpStatus.BAD_REQUEST, "INVALID_TENANT_MEMBER_INPUT", "请提供有效的用户名");
	}

	@ExceptionHandler(TenantAdminRequiredException.class)
	ResponseEntity<ApiErrorResponse> adminRequired() {
		return error(HttpStatus.FORBIDDEN, "TENANT_ADMIN_REQUIRED", "需要目标企业的管理员权限");
	}

	@ExceptionHandler(TargetPlatformUserNotFoundException.class)
	ResponseEntity<ApiErrorResponse> targetUserNotFound() {
		return error(HttpStatus.NOT_FOUND, "PLATFORM_USER_NOT_FOUND", "目标用户不存在");
	}

	@ExceptionHandler(TenantMemberAlreadyExistsException.class)
	ResponseEntity<ApiErrorResponse> memberAlreadyExists() {
		return error(HttpStatus.CONFLICT, "TENANT_MEMBER_ALREADY_EXISTS", "该用户已经是企业成员");
	}

	@ExceptionHandler(TenantMembershipRequiredException.class)
	ResponseEntity<ApiErrorResponse> membershipRequired() {
		return error(HttpStatus.FORBIDDEN, "TENANT_MEMBERSHIP_REQUIRED", "无权访问目标租户");
	}

	private static PlatformUserPrincipal authenticatedCaller(Authentication authentication) {
		return PlatformUserDetails.authenticatedUser(authentication)
				.map(user -> new PlatformUserPrincipal(user.userId()))
				.orElse(null);
	}

	private static ResponseEntity<ApiErrorResponse> authenticationRequired() {
		return error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "需要已认证的调用方身份");
	}

	private static ResponseEntity<ApiErrorResponse> invalidTenantId() {
		return error(HttpStatus.BAD_REQUEST, "INVALID_TENANT_ID", "租户 ID 必须是有效的正整数");
	}

	private static ResponseEntity<ApiErrorResponse> error(HttpStatus status, String code, String message) {
		return ApiResponses.error(status, code, message);
	}
}
