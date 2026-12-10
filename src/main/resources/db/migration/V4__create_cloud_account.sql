CREATE TABLE cloud_account (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    provider VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    external_account_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    display_name VARCHAR(128) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_cloud_account_tenant_provider_external UNIQUE (tenant_id, provider, external_account_id),
    CONSTRAINT uk_cloud_account_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_cloud_account_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_cloud_account_provider CHECK (provider = 'MOCK' AND CHAR_LENGTH(provider) = 4)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
