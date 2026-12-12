ALTER TABLE sync_job
    ADD COLUMN execution_number INT NOT NULL DEFAULT 0,
    ADD COLUMN execution_expires_at DATETIME(6) NULL,
    ADD INDEX ix_sync_job_status_expiry_id (status, execution_expires_at, id);

UPDATE sync_job
SET execution_number = 1,
    execution_expires_at = CASE WHEN status = 'RUNNING' THEN UTC_TIMESTAMP(6) ELSE NULL END
WHERE status IN ('RUNNING', 'SUCCEEDED', 'FAILED');
