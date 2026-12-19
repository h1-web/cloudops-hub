package com.cloudopshub.cloudaccount.credential;

import java.util.Base64;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CredentialKeyringTest {
	private static String key(byte value) {
		byte[] bytes = new byte[32];
		java.util.Arrays.fill(bytes, value);
		return Base64.getEncoder().encodeToString(bytes);
	}

	@Test
	void parsesVersionedKeysAndSelectsTheActiveVersion() {
		var keyring = new CredentialKeyring(2, "1:" + key((byte) 1) + ", 2:" + key((byte) 2));

		assertThat(keyring.activeKeyVersion()).isEqualTo(2);
		assertThat(keyring.keyFor(1)).isEqualTo(key((byte) 1));
		assertThat(keyring.keyFor(2)).isEqualTo(key((byte) 2));
		assertThatThrownBy(() -> keyring.keyFor(3)).isInstanceOf(CredentialAccessException.class);
	}

	@Test
	void allowsAnEmptyKeyringButRejectsMalformedEntries() {
		var empty = new CredentialKeyring(1, "");
		assertThatThrownBy(() -> empty.keyFor(1)).isInstanceOf(CredentialAccessException.class);

		assertThatThrownBy(() -> new CredentialKeyring(1, "nocolon")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new CredentialKeyring(1, "x:" + key((byte) 1))).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new CredentialKeyring(1, "1:not-base64!"))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new CredentialKeyring(1, "1:" + Base64.getEncoder().encodeToString(new byte[16])))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
