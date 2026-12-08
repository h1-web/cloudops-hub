package com.cloudopshub.identity.security;

import java.util.List;
import java.util.Optional;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;

public final class PlatformUserDetails extends User {
	private final long userId;

	public PlatformUserDetails(long userId, String username, String passwordHash) {
		super(username, passwordHash, List.of());
		this.userId = userId;
	}

	public long userId() {
		return userId;
	}

	public static Optional<PlatformUserDetails> authenticatedUser(Authentication authentication) {
		if (authentication == null || !authentication.isAuthenticated()
				|| authentication instanceof AnonymousAuthenticationToken
				|| !(authentication.getPrincipal() instanceof PlatformUserDetails user)) {
			return Optional.empty();
		}
		return Optional.of(user);
	}
}
