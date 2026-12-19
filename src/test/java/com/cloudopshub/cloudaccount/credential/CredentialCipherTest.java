package com.cloudopshub.cloudaccount.credential;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CredentialCipherTest {
	private static final String KEY_V1 = Base64.getEncoder().encodeToString(fill((byte) 1));
	private static final String KEY_V2 = Base64.getEncoder().encodeToString(fill((byte) 2));
	private static final String OTHER_KEY = Base64.getEncoder().encodeToString(fill((byte) 3));
	private static final String SECRET = "cloud-secret-token-12345";

	private final CredentialCipher cipher = new CredentialCipher();

	private static byte[] fill(byte value) {
		byte[] bytes = new byte[32];
		java.util.Arrays.fill(bytes, value);
		return bytes;
	}

	@Test
	void roundTripsAPlaintext() {
		var encrypted = cipher.encrypt(SECRET, 1, KEY_V1);

		assertThat(encrypted.keyVersion()).isEqualTo(1);
		assertThat(cipher.decrypt(encrypted.ciphertext(), encrypted.keyVersion(), KEY_V1)).isEqualTo(SECRET);
	}

	@Test
	void ciphertextDoesNotContainThePlaintext() {
		var encrypted = cipher.encrypt(SECRET, 1, KEY_V1);
		String raw = new String(encrypted.ciphertext(), StandardCharsets.ISO_8859_1);

		assertThat(raw).doesNotContain(SECRET);
	}

	@Test
	void sameplaintextProducesDifferentCiphertextsBecauseOfFreshIv() {
		var first = cipher.encrypt(SECRET, 1, KEY_V1);
		var second = cipher.encrypt(SECRET, 1, KEY_V1);

		assertThat(second.ciphertext()).isNotEqualTo(first.ciphertext());
	}

	@Test
	void wrongKeyOrTamperedCiphertextCannotBeDecrypted() {
		var encrypted = cipher.encrypt(SECRET, 1, KEY_V1);

		assertThatThrownBy(() -> cipher.decrypt(encrypted.ciphertext(), encrypted.keyVersion(), OTHER_KEY))
				.isInstanceOf(CredentialAccessException.class);
		byte[] tampered = encrypted.ciphertext().clone();
		tampered[tampered.length - 1] ^= 1;
		assertThatThrownBy(() -> cipher.decrypt(tampered, encrypted.keyVersion(), KEY_V1))
				.isInstanceOf(CredentialAccessException.class);
	}

	@Test
	void olderKeyVersionRemainsReadableAfterANewVersionIsAdded() {
		var oldCiphertext = cipher.encrypt(SECRET, 1, KEY_V1);

		assertThat(cipher.decrypt(oldCiphertext.ciphertext(), 1, KEY_V1)).isEqualTo(SECRET);
		assertThatThrownBy(() -> cipher.decrypt(oldCiphertext.ciphertext(), 1, KEY_V2))
				.isInstanceOf(CredentialAccessException.class);
	}

	@Test
	void rejectsMissingOrMisSizedKeys() {
		assertThatThrownBy(() -> cipher.encrypt(SECRET, 1, null))
				.isInstanceOf(CredentialAccessException.class);
		String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
		assertThatThrownBy(() -> cipher.encrypt(SECRET, 1, shortKey))
				.isInstanceOf(CredentialAccessException.class);
		assertThatThrownBy(() -> cipher.encrypt(SECRET, 1, "not base64!"))
				.isInstanceOf(CredentialAccessException.class);
	}

	@Test
	void rejectsMalformedCiphertext() {
		assertThatThrownBy(() -> cipher.decrypt(new byte[4], 1, KEY_V1))
				.isInstanceOf(CredentialAccessException.class);
	}
}
