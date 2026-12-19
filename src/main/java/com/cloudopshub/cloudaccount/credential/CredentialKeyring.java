package com.cloudopshub.cloudaccount.credential;

import java.util.HashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Resolves credential encryption keys by version. Configured via
 * {@code cloudops.credentials.keys} as comma-separated {@code version:base64} entries and
 * {@code cloudops.credentials.active-key-version}. An absent keyring is allowed (the demo does
 * not need credentials); malformed entries or keys that are not 32 bytes fail at construction.
 */
@Component
public class CredentialKeyring {
	private final Map<Integer, String> keys = new HashMap<>();
	private final int activeKeyVersion;

	public CredentialKeyring(
			@Value("${cloudops.credentials.active-key-version:1}") int activeKeyVersion,
			@Value("${cloudops.credentials.keys:}") String configuredKeys) {
		this.activeKeyVersion = activeKeyVersion;
		if (configuredKeys != null && !configuredKeys.isBlank()) {
			for (String entry : configuredKeys.split(",")) {
				String trimmed = entry.strip();
				if (trimmed.isEmpty()) {
					continue;
				}
				int separator = trimmed.indexOf(':');
				if (separator <= 0 || separator == trimmed.length() - 1) {
					throw new IllegalArgumentException("Credential key entries must be version:base64");
				}
				int version;
				try {
					version = Integer.parseInt(trimmed.substring(0, separator));
				} catch (NumberFormatException exception) {
					throw new IllegalArgumentException("Credential key version must be an integer", exception);
				}
				byte[] decoded;
				try {
					decoded = java.util.Base64.getDecoder().decode(trimmed.substring(separator + 1));
				} catch (IllegalArgumentException exception) {
					throw new IllegalArgumentException("Credential key must be valid Base64", exception);
				}
				if (decoded.length != 32) {
					throw new IllegalArgumentException("Credential key must be 32 bytes");
				}
				keys.put(version, trimmed.substring(separator + 1));
			}
		}
	}

	public int activeKeyVersion() {
		return activeKeyVersion;
	}

	public String keyFor(int version) {
		String key = keys.get(version);
		if (key == null) {
			throw new CredentialAccessException("No credential key configured for version " + version);
		}
		return key;
	}
}
