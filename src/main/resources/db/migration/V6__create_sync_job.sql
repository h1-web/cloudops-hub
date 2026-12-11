CREATE TABLE sync_job (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    cloud_account_id BIGINT NOT NULL,
    requested_by_user_id BIGINT NOT NULL,
    idempotency_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_sync_job_request UNIQUE (tenant_id, cloud_account_id, requested_by_user_id, idempotency_key),
    CONSTRAINT fk_sync_job_tenant_account FOREIGN KEY (tenant_id, cloud_account_id)
        REFERENCES cloud_account (tenant_id, id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_sync_job_requested_by_user FOREIGN KEY (requested_by_user_id)
        REFERENCES platform_user (id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
