package com.cloudopshub.identity.service;

import com.cloudopshub.identity.mapper.PlatformUserCredentialMapper;
import com.cloudopshub.identity.mapper.PlatformUserCredentialMapper.LoginCredential;
import com.cloudopshub.identity.security.PlatformUserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class PlatformUserDetailsService implements UserDetailsService {
	private final PlatformUserCredentialMapper credentialMapper;

	public PlatformUserDetailsService(PlatformUserCredentialMapper credentialMapper) {
		this.credentialMapper = credentialMapper;
	}

	@Override
	public PlatformUserDetails loadUserByUsername(String username) {
		String normalizedUsername = PlatformUserService.normalizeUsername(username);
		LoginCredential credential = normalizedUsername.isEmpty() ? null : credentialMapper.findByUsername(normalizedUsername);
		if (credential == null) {
			throw new UsernameNotFoundException("Login credentials are unavailable");
		}
		return new PlatformUserDetails(credential.userId(), credential.username(), credential.passwordHash());
	}
}
