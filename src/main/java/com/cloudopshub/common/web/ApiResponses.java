package com.cloudopshub.common.web;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** Builds the shared no-store JSON error response used by controllers and security handlers. */
public final class ApiResponses {

	private ApiResponses() {
	}

	public static ResponseEntity<ApiErrorResponse> error(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
				.body(new ApiErrorResponse(code, message));
	}
}
