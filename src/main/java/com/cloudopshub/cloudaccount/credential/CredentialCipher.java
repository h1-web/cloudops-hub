package com.cloudopshub.cloudaccount.credential;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AES-256-GCM encryption for cloud account credentials. Each {@code encrypt} uses a fresh random
 * 96-bit IV; the stored value is {@code [iv:12][ciphertext||tag]}. Keys are supplied per version
 * so old ciphertexts remain readable after rotation.
 */
public final class CredentialCipher {
	private static final int IV_LENGTH = 12;
	private static final int TAG_BITS = 128;
	private static final int KEY_BYTES = 32;
	private static final String ALGORITHM = "AES/GCM/NoPadding";

	private final SecureRandom random = new SecureRandom();

	public record Encrypted(byte[] ciphertext, int keyVersion) {
	}

	/** Encrypts {@code plaintext} with the key for {@code keyVersion}. */
	public Encrypted encrypt(String plaintext, int keyVersion, String base64Key) {
		byte[] key = decodeKey(base64Key);
		byte[] iv = new byte[IV_LENGTH];
		random.nextBytes(iv);
		try {
			Cipher cipher = Cipher.getInstance(ALGORITHM);
			cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
			byte[] sealed = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
			byte[] result = new byte[IV_LENGTH + sealed.length];
			System.arraycopy(iv, 0, result, 0, IV_LENGTH);
			System.arraycopy(sealed, 0, result, IV_LENGTH, sealed.length);
			return new Encrypted(result, keyVersion);
		} catch (GeneralSecurityException exception) {
			throw new CredentialAccessException("Credential encryption failed", exception);
		}
	}

	/** Decrypts {@code ciphertext} using the key for {@code keyVersion}. */
	public String decrypt(byte[] ciphertext, int keyVersion, String base64Key) {
		byte[] key = decodeKey(base64Key);
		if (ciphertext == null || ciphertext.length <= IV_LENGTH) {
			throw new CredentialAccessException("Credential ciphertext is malformed");
		}
		byte[] iv = new byte[IV_LENGTH];
		System.arraycopy(ciphertext, 0, iv, 0, IV_LENGTH);
		byte[] sealed = new byte[ciphertext.length - IV_LENGTH];
		System.arraycopy(ciphertext, IV_LENGTH, sealed, 0, sealed.length);
		try {
			Cipher cipher = Cipher.getInstance(ALGORITHM);
			cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
			return new String(cipher.doFinal(sealed), StandardCharsets.UTF_8);
		} catch (GeneralSecurityException exception) {
			throw new CredentialAccessException("Credential decryption failed", exception);
		}
	}

	private static byte[] decodeKey(String base64Key) {
		if (base64Key == null || base64Key.isBlank()) {
			throw new CredentialAccessException("No credential key configured for this key version");
		}
		byte[] key;
		try {
			key = Base64.getDecoder().decode(base64Key);
		} catch (IllegalArgumentException exception) {
			throw new CredentialAccessException("Credential key is not valid Base64", exception);
		}
		if (key.length != KEY_BYTES) {
			throw new CredentialAccessException("Credential key must be 32 bytes");
		}
		return key;
	}
}
