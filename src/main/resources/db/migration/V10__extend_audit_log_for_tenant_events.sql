ALTER TABLE audit_log
    DROP CHECK ck_audit_log_target,
    DROP CHECK ck_audit_log_action,
    DROP CHECK ck_audit_log_outcome;

ALTER TABLE audit_log
    ADD CONSTRAINT ck_audit_log_target CHECK (
        target_id > 0 AND (
            (target_type = 'CLOUD_ACCOUNT' AND requested_by_user_id IS NULL)
            OR (target_type = 'SYNC_JOB' AND requested_by_user_id IS NOT NULL AND requested_by_user_id > 0)
            OR (target_type IN ('TENANT', 'TENANT_MEMBER') AND requested_by_user_id IS NULL)
        )
    ),
    ADD CONSTRAINT ck_audit_log_action CHECK (
        (action = 'CLOUD_ACCOUNT_REGISTERED' AND target_type = 'CLOUD_ACCOUNT'
            AND actor_type = 'USER' AND execution_number = 0)
        OR (action = 'SYNC_JOB_CREATED' AND target_type = 'SYNC_JOB'
            AND actor_type = 'USER' AND actor_user_id = requested_by_user_id AND execution_number = 0)
        OR (action = 'SYNC_JOB_RETRIED' AND target_type = 'SYNC_JOB'
            AND actor_type = 'USER' AND execution_number > 0)
        OR (action IN ('SYNC_EXECUTION_SUCCEEDED', 'SYNC_EXECUTION_FAILED', 'SYNC_EXECUTION_INTERRUPTED')
            AND target_type = 'SYNC_JOB' AND actor_type = 'SYSTEM' AND execution_number > 0)
        OR (action = 'TENANT_CREATED' AND target_type = 'TENANT'
            AND actor_type = 'USER' AND execution_number = 0)
        OR (action = 'TENANT_MEMBER_ADDED' AND target_type = 'TENANT_MEMBER'
            AND actor_type = 'USER' AND execution_number = 0)
    ),
    ADD CONSTRAINT ck_audit_log_outcome CHECK (
        (action IN ('CLOUD_ACCOUNT_REGISTERED', 'SYNC_JOB_CREATED', 'SYNC_JOB_RETRIED', 'SYNC_EXECUTION_SUCCEEDED',
                    'TENANT_CREATED', 'TENANT_MEMBER_ADDED')
            AND outcome = 'SUCCEEDED' AND reason_code IS NULL)
        OR (action = 'SYNC_EXECUTION_FAILED' AND outcome = 'FAILED' AND reason_code IS NOT NULL
            AND reason_code IN ('REQUESTER_NOT_ADMIN', 'CLOUD_ACCOUNT_NOT_FOUND', 'CLOUD_READ_FAILED', 'SYNC_EXECUTION_FAILED'))
        OR (action = 'SYNC_EXECUTION_INTERRUPTED' AND outcome = 'FAILED' AND reason_code IS NOT NULL
            AND reason_code = 'SYNC_EXECUTION_INTERRUPTED')
    );
