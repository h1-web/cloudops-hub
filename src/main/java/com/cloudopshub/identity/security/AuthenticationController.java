package com.cloudopshub.identity.security;

import com.cloudopshub.identity.security.ApiSecurityConfiguration.ApiError;
import com.cloudopshub.identity.security.ApiSecurityConfiguration.CurrentUserResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthenticationController {
	@GetMapping("/api/v1/auth/csrf")
	public ResponseEntity<CsrfResponse> csrf(CsrfToken token) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(new CsrfResponse(token.getHeaderName(), token.getToken()));
	}

	@GetMapping("/api/v1/auth/me")
	public ResponseEntity<?> currentUser(Authentication authentication) {
		PlatformUserDetails user = PlatformUserDetails.authenticatedUser(authentication).orElse(null);
		if (user == null) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).cacheControl(CacheControl.noStore())
					.body(new ApiError("AUTHENTICATION_REQUIRED", "需要已认证的调用方身份"));
		}
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(CurrentUserResponse.from(user));
	}

	public record CsrfResponse(String headerName, String token) {
	}
}
