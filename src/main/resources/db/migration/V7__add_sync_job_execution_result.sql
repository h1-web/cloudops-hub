ALTER TABLE sync_job
    ADD COLUMN started_at DATETIME(6) NULL,
    ADD COLUMN finished_at DATETIME(6) NULL,
    ADD COLUMN resource_count INT UNSIGNED NULL,
    ADD COLUMN failure_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD INDEX ix_sync_job_status_id (status, id),
    ADD INDEX ix_sync_job_tenant_id (tenant_id, id);
