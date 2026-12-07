package com.cloudopshub.identity.security;

import java.security.Principal;

public record PlatformUserPrincipal(long userId) implements Principal {

	public PlatformUserPrincipal {
		if (userId <= 0) {
			throw new IllegalArgumentException("Platform user ID must be positive");
		}
	}

	@Override
	public String getName() {
		return Long.toString(userId);
	}
}
