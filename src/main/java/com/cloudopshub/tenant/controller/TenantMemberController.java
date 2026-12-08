package com.cloudopshub.tenant.controller;

import java.util.regex.Pattern;

import com.cloudopshub.identity.security.PlatformUserDetails;
import com.cloudopshub.identity.security.PlatformUserPrincipal;
import com.cloudopshub.tenant.dto.ApiErrorResponse;
import com.cloudopshub.tenant.dto.MyTenantRoleResponse;
import com.cloudopshub.tenant.dto.MyTenantsResponse;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.service.TenantMemberService;
import com.cloudopshub.tenant.service.TenantMembershipRequiredException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TenantMemberController {

	private static final Pattern TENANT_ID = Pattern.compile("[0-9]+");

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

		if (!TENANT_ID.matcher(tenantId).matches()) {
			return invalidTenantId();
		}
		long targetTenantId;
		try {
			targetTenantId = Long.parseLong(tenantId);
		} catch (NumberFormatException exception) {
			return invalidTenantId();
		}
		if (targetTenantId <= 0) {
			return invalidTenantId();
		}

		TenantRole role = tenantMemberService.requireMemberRole(targetTenantId, caller.userId());
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(new MyTenantRoleResponse(targetTenantId, role));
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
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
				.body(new ApiErrorResponse(code, message));
	}
}
