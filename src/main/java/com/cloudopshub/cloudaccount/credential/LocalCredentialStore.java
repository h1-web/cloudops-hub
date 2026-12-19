package com.cloudopshub.cloudaccount.credential;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores cloud account credentials encrypted at rest. Plaintext never leaves this class except
 * through {@link #read(long, long)} for the caller that explicitly asks for it.
 */
@Service
public class LocalCredentialStore implements CredentialStore {
	private final CloudAccountCredentialMapper mapper;
	private final CredentialKeyring keyring;
	private final CredentialCipher cipher = new CredentialCipher();

	public LocalCredentialStore(CloudAccountCredentialMapper mapper, CredentialKeyring keyring) {
		this.mapper = mapper;
		this.keyring = keyring;
	}

	@Override
	@Transactional
	public void store(long tenantId, long cloudAccountId, String secret) {
		if (secret == null || secret.isEmpty()) {
			throw new IllegalArgumentException("Credential must not be empty");
		}
		int active = keyring.activeKeyVersion();
		var encrypted = cipher.encrypt(secret, active, keyring.keyFor(active));
		LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
		if (mapper.selectByAccount(tenantId, cloudAccountId) == null) {
			mapper.insert(tenantId, cloudAccountId, encrypted.keyVersion(), encrypted.ciphertext(), now);
		} else {
			mapper.update(tenantId, cloudAccountId, encrypted.keyVersion(), encrypted.ciphertext(), now);
		}
	}

	@Override
	@Transactional(readOnly = true)
	public String read(long tenantId, long cloudAccountId) {
		var row = mapper.selectByAccount(tenantId, cloudAccountId);
		if (row == null) {
			throw new CredentialAccessException("Credential not found");
		}
		return cipher.decrypt(row.ciphertext(), row.keyVersion(), keyring.keyFor(row.keyVersion()));
	}

	@Override
	@Transactional
	public int rotate(long tenantId, long cloudAccountId) {
		var row = mapper.selectByAccount(tenantId, cloudAccountId);
		if (row == null) {
			throw new CredentialAccessException("Credential not found");
		}
		String plaintext = cipher.decrypt(row.ciphertext(), row.keyVersion(), keyring.keyFor(row.keyVersion()));
		int active = keyring.activeKeyVersion();
		var encrypted = cipher.encrypt(plaintext, active, keyring.keyFor(active));
		LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
		mapper.update(tenantId, cloudAccountId, encrypted.keyVersion(), encrypted.ciphertext(), now);
		return encrypted.keyVersion();
	}

	@Override
	@Transactional
	public void delete(long tenantId, long cloudAccountId) {
		mapper.delete(tenantId, cloudAccountId);
	}
}
