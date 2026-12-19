package com.cloudopshub.cloudaccount.credential;

/**
 * Stores and retrieves per-account cloud credentials. Implementations must never expose the
 * plaintext outside this boundary; callers receive only decrypted values they explicitly ask for.
 */
public interface CredentialStore {

	/** Creates or replaces the credential of an account. */
	void store(long tenantId, long cloudAccountId, String secret);

	/** Returns the decrypted credential, or throws if it is missing. */
	String read(long tenantId, long cloudAccountId);

	/** Re-encrypts an existing credential with the active key version. */
	int rotate(long tenantId, long cloudAccountId);

	/** Removes the credential of an account, if any. */
	void delete(long tenantId, long cloudAccountId);
}
