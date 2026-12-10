CREATE TABLE cloud_resource (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    cloud_account_id BIGINT NOT NULL,
    resource_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    region VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    external_resource_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    display_name VARCHAR(128) NOT NULL,
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    last_seen_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_cloud_resource_identity UNIQUE
        (tenant_id, cloud_account_id, resource_type, region, external_resource_id),
    KEY ix_cloud_resource_tenant_id (tenant_id, id),
    KEY ix_cloud_resource_tenant_account_id (tenant_id, cloud_account_id, id),
    CONSTRAINT fk_cloud_resource_tenant_account FOREIGN KEY (tenant_id, cloud_account_id)
        REFERENCES cloud_account (tenant_id, id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_cloud_resource_type CHECK (resource_type = 'VM_INSTANCE' AND CHAR_LENGTH(resource_type) = 11),
    CONSTRAINT ck_cloud_resource_status CHECK (status IN ('RUNNING', 'STOPPED', 'UNKNOWN') AND CHAR_LENGTH(status) = 7),
    CONSTRAINT ck_cloud_resource_region CHECK (REGEXP_LIKE(region, '^[a-z0-9]+(-[a-z0-9]+)*$', 'c')
        AND NOT REGEXP_LIKE(region, '[^a-z0-9-]', 'c')),
    CONSTRAINT ck_cloud_resource_external_id CHECK (CHAR_LENGTH(external_resource_id) > 0
        AND NOT REGEXP_LIKE(external_resource_id, '[^A-Za-z0-9._-]', 'c'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
