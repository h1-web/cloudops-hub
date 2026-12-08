package com.cloudopshub.tenant.controller;

import com.cloudopshub.identity.security.PlatformUserDetails;
import com.cloudopshub.tenant.dto.ApiErrorResponse;
import com.cloudopshub.tenant.dto.CreateTenantRequest;
import com.cloudopshub.tenant.dto.CreateTenantResponse;
import com.cloudopshub.tenant.service.TenantCodeConflictException;
import com.cloudopshub.tenant.service.TenantService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TenantController {
	private final TenantService tenantService;

	public TenantController(TenantService tenantService) {
		this.tenantService = tenantService;
	}

	@PostMapping("/api/v1/tenants")
	public ResponseEntity<?> createTenant(@Valid @RequestBody CreateTenantRequest input, Authentication authentication) {
		PlatformUserDetails creator = PlatformUserDetails.authenticatedUser(authentication).orElse(null);
		if (creator == null) {
			return error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "需要已认证的调用方身份");
		}
		var tenant = tenantService.createTenant(input.code(), input.displayName(), creator.userId());
		return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
				.body(CreateTenantResponse.from(tenant));
	}

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
	ResponseEntity<ApiErrorResponse> invalidTenantInput() {
		return error(HttpStatus.BAD_REQUEST, "INVALID_TENANT_INPUT", "请提供有效的企业编码和显示名称");
	}

	@ExceptionHandler(TenantCodeConflictException.class)
	ResponseEntity<ApiErrorResponse> codeConflict() {
		return error(HttpStatus.CONFLICT, "TENANT_CODE_CONFLICT", "企业编码已被使用");
	}

	@ExceptionHandler(HttpMediaTypeNotSupportedException.class)
	ResponseEntity<ApiErrorResponse> unsupportedMediaType() {
		return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", "请求体必须使用 JSON");
	}

	private static ResponseEntity<ApiErrorResponse> error(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
				.body(new ApiErrorResponse(code, message));
	}
}
