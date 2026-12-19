CREATE TABLE cloud_account_credential (
    cloud_account_id BIGINT NOT NULL,
    tenant_id BIGINT NOT NULL,
    key_version INT NOT NULL,
    ciphertext VARBINARY(2048) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (cloud_account_id),
    CONSTRAINT fk_cloud_account_credential_account FOREIGN KEY (cloud_account_id)
        REFERENCES cloud_account (id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_cloud_account_credential_tenant FOREIGN KEY (tenant_id)
        REFERENCES tenant (id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_cloud_account_credential_key_version CHECK (key_version > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
