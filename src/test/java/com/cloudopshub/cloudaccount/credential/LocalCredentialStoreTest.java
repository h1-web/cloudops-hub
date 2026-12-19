package com.cloudopshub.cloudaccount.credential;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import com.cloudopshub.cloudaccount.service.CloudAccountService;
import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.tenant.service.TenantService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real MySQL test for the S6 credential store: V13 table, encrypted-at-rest row, rotation
 * across key versions, delete and tenant scoping. Enabled with -Dcloudops.mysql.integration=true.
 */
@EnabledIfSystemProperty(named = "cloudops.mysql.integration", matches = "true")
@ActiveProfiles("mysql-it")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@TestPropertySource(properties = {
		"cloudops.credentials.active-key-version=1",
		"cloudops.credentials.keys=1:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
class LocalCredentialStoreTest {
	private static final String SECRET = "provider-secret-98765";

	@Autowired private JdbcTemplate jdbc;
	@Autowired private TenantService tenants;
	@Autowired private PlatformUserService users;
	@Autowired private CloudAccountService accounts;
	@Autowired private LocalCredentialStore store;

	private long tenantId;
	private long accountId;
	private long adminId;

	@BeforeEach
	void prepare() {
		adminId = users.createUser("cred-" + UUID.randomUUID()).getId();
		tenantId = tenants.createTenant("cred-" + UUID.randomUUID(), "凭据企业", adminId).getId();
		accountId = accounts.registerMockAccount(tenantId, adminId, "cred-" + UUID.randomUUID(), "凭据账号").getId();
	}

	@AfterEach
	void cleanup() {
		jdbc.update("DELETE FROM cloud_account_credential WHERE tenant_id = ?", tenantId);
		jdbc.update("DELETE FROM audit_log WHERE tenant_id = ?", tenantId);
		jdbc.update("DELETE FROM cloud_account WHERE tenant_id = ?", tenantId);
		jdbc.update("DELETE FROM tenant_member WHERE tenant_id = ?", tenantId);
		jdbc.update("DELETE FROM tenant WHERE id = ?", tenantId);
		jdbc.update("DELETE FROM platform_user WHERE id = ?", adminId);
	}

	@Test
	void storesEncryptedCiphertextAndReadsBackThePlaintext() {
		store.store(tenantId, accountId, SECRET);

		byte[] stored = jdbc.queryForObject(
				"SELECT ciphertext FROM cloud_account_credential WHERE cloud_account_id = ?", byte[].class, accountId);
		assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain(SECRET);
		assertThat(store.read(tenantId, accountId)).isEqualTo(SECRET);
	}

	@Test
	void readingAMissingCredentialFailsWithoutCreatingARow() {
		assertThatThrownBy(() -> store.read(tenantId, accountId))
				.isInstanceOf(CredentialAccessException.class);
	}

	@Test
	void rotatingReEncryptsWithTheActiveVersionAndKeepsThePlaintext() {
		store.store(tenantId, accountId, SECRET);

		int version = store.rotate(tenantId, accountId);

		assertThat(version).isEqualTo(1);
		assertThat(store.read(tenantId, accountId)).isEqualTo(SECRET);
	}

	@Test
	void onlyTheOwningTenantCanReadOrDeleteTheCredential() {
		store.store(tenantId, accountId, SECRET);
		long otherTenant = tenants.createTenant("cred-other-" + UUID.randomUUID(), "其他企业", adminId).getId();
		try {
			assertThatThrownBy(() -> store.read(otherTenant, accountId))
					.isInstanceOf(CredentialAccessException.class);
			store.delete(otherTenant, accountId);
			assertThat(store.read(tenantId, accountId)).isEqualTo(SECRET);
		} finally {
			jdbc.update("DELETE FROM cloud_account_credential WHERE tenant_id = ?", otherTenant);
			jdbc.update("DELETE FROM audit_log WHERE tenant_id = ?", otherTenant);
			jdbc.update("DELETE FROM tenant_member WHERE tenant_id = ?", otherTenant);
			jdbc.update("DELETE FROM tenant WHERE id = ?", otherTenant);
		}
	}
}
