package com.cloudopshub.tenant.controller;

import com.cloudopshub.common.web.ApiErrorResponse;
import com.cloudopshub.common.web.ApiResponses;
import com.cloudopshub.identity.security.PlatformUserDetails;
import com.cloudopshub.identity.security.PlatformUserPrincipal;
import com.cloudopshub.tenant.dto.AddTenantMemberRequest;
import com.cloudopshub.tenant.dto.AddTenantMemberResponse;
import com.cloudopshub.tenant.dto.ChangeTenantMemberRoleRequest;
import com.cloudopshub.tenant.dto.MyTenantRoleResponse;
import com.cloudopshub.tenant.dto.MyTenantsResponse;
import com.cloudopshub.tenant.dto.TenantMemberRoleResponse;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.service.TargetPlatformUserNotFoundException;
import com.cloudopshub.tenant.service.TenantAdminRequiredException;
import com.cloudopshub.tenant.service.TenantLastAdminRequiredException;
import com.cloudopshub.tenant.service.TenantMemberAlreadyExistsException;
import com.cloudopshub.tenant.service.TenantMemberNotFoundException;
import com.cloudopshub.tenant.service.TenantMemberService;
import com.cloudopshub.tenant.service.TenantMemberService.RemovedMember;
import com.cloudopshub.tenant.service.TenantMembershipRequiredException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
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

	@PutMapping("/api/v1/tenants/{tenantId}/members/{userId}")
	public ResponseEntity<?> changeRole(@PathVariable("tenantId") String tenantId,
			@PathVariable("userId") String userId,
			@Valid @RequestBody ChangeTenantMemberRoleRequest input, Authentication authentication) {
		PlatformUserPrincipal caller = authenticatedCaller(authentication);
		if (caller == null) {
			return authenticationRequired();
		}
		Long targetTenantId = parseId(tenantId);
		if (targetTenantId == null) {
			return invalidTenantId();
		}
		Long targetUserId = parseId(userId);
		if (targetUserId == null) {
			return invalidMemberId();
		}
		tenantMemberService.changeRole(targetTenantId, caller.userId(), targetUserId, input.role());
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(new TenantMemberRoleResponse(Long.toString(targetTenantId), Long.toString(targetUserId), input.role()));
	}

	@DeleteMapping("/api/v1/tenants/{tenantId}/members/{userId}")
	public ResponseEntity<?> removeMember(@PathVariable("tenantId") String tenantId,
			@PathVariable("userId") String userId, Authentication authentication) {
		PlatformUserPrincipal caller = authenticatedCaller(authentication);
		if (caller == null) {
			return authenticationRequired();
		}
		Long targetTenantId = parseId(tenantId);
		if (targetTenantId == null) {
			return invalidTenantId();
		}
		Long targetUserId = parseId(userId);
		if (targetUserId == null) {
			return invalidMemberId();
		}
		if (tenantMemberService.removeMember(targetTenantId, caller.userId(), targetUserId) == RemovedMember.NOT_FOUND) {
			return memberNotFound();
		}
		return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
	}

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
	ResponseEntity<ApiErrorResponse> invalidMemberInput(HttpServletRequest request) {
		if ("PUT".equals(request.getMethod())) {
			return error(HttpStatus.BAD_REQUEST, "INVALID_TENANT_MEMBER_INPUT", "请提供有效的成员角色");
		}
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

	@ExceptionHandler(TenantMemberNotFoundException.class)
	ResponseEntity<ApiErrorResponse> memberNotFound() {
		return error(HttpStatus.NOT_FOUND, "TENANT_MEMBER_NOT_FOUND", "企业成员不存在");
	}

	@ExceptionHandler(TenantLastAdminRequiredException.class)
	ResponseEntity<ApiErrorResponse> lastAdminRequired() {
		return error(HttpStatus.CONFLICT, "TENANT_LAST_ADMIN_REQUIRED", "企业至少需要保留一名管理员");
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

	private static ResponseEntity<ApiErrorResponse> invalidMemberId() {
		return error(HttpStatus.BAD_REQUEST, "INVALID_TENANT_MEMBER_ID", "成员用户 ID 必须是有效的正整数");
	}

	private static ResponseEntity<ApiErrorResponse> error(HttpStatus status, String code, String message) {
		return ApiResponses.error(status, code, message);
	}
}
