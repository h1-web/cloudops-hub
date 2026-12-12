CREATE TABLE audit_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    actor_type VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_user_id BIGINT NULL,
    action VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    target_type VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    target_id BIGINT NOT NULL,
    outcome VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason_code VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
    requested_by_user_id BIGINT NULL,
    execution_number INT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY ix_audit_log_tenant_id (tenant_id, id),
    CONSTRAINT uk_audit_log_event UNIQUE (tenant_id, target_type, target_id, action, execution_number),
    CONSTRAINT fk_audit_log_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_audit_log_actor CHECK (
        (actor_type = 'USER' AND actor_user_id IS NOT NULL AND actor_user_id > 0)
        OR (actor_type = 'SYSTEM' AND actor_user_id IS NULL)
    ),
    CONSTRAINT ck_audit_log_target CHECK (
        target_id > 0 AND (
            (target_type = 'CLOUD_ACCOUNT' AND requested_by_user_id IS NULL)
            OR (target_type = 'SYNC_JOB' AND requested_by_user_id IS NOT NULL AND requested_by_user_id > 0)
        )
    ),
    CONSTRAINT ck_audit_log_action CHECK (
        (action = 'CLOUD_ACCOUNT_REGISTERED' AND target_type = 'CLOUD_ACCOUNT'
            AND actor_type = 'USER' AND execution_number = 0)
        OR (action = 'SYNC_JOB_CREATED' AND target_type = 'SYNC_JOB'
            AND actor_type = 'USER' AND actor_user_id = requested_by_user_id AND execution_number = 0)
        OR (action = 'SYNC_JOB_RETRIED' AND target_type = 'SYNC_JOB'
            AND actor_type = 'USER' AND execution_number > 0)
        OR (action IN ('SYNC_EXECUTION_SUCCEEDED', 'SYNC_EXECUTION_FAILED', 'SYNC_EXECUTION_INTERRUPTED')
            AND target_type = 'SYNC_JOB' AND actor_type = 'SYSTEM' AND execution_number > 0)
    ),
    CONSTRAINT ck_audit_log_outcome CHECK (
        (action IN ('CLOUD_ACCOUNT_REGISTERED', 'SYNC_JOB_CREATED', 'SYNC_JOB_RETRIED', 'SYNC_EXECUTION_SUCCEEDED')
            AND outcome = 'SUCCEEDED' AND reason_code IS NULL)
        OR (action = 'SYNC_EXECUTION_FAILED' AND outcome = 'FAILED' AND reason_code IS NOT NULL
            AND reason_code IN ('REQUESTER_NOT_ADMIN', 'CLOUD_ACCOUNT_NOT_FOUND', 'CLOUD_READ_FAILED', 'SYNC_EXECUTION_FAILED'))
        OR (action = 'SYNC_EXECUTION_INTERRUPTED' AND outcome = 'FAILED' AND reason_code IS NOT NULL
            AND reason_code = 'SYNC_EXECUTION_INTERRUPTED')
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
