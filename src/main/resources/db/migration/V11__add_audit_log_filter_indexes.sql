ALTER TABLE audit_log
    ADD INDEX ix_audit_log_tenant_action_id (tenant_id, action, id),
    ADD INDEX ix_audit_log_tenant_outcome_id (tenant_id, outcome, id),
    ADD INDEX ix_audit_log_tenant_target_type_id (tenant_id, target_type, id),
    ADD INDEX ix_audit_log_tenant_occurred_at_id (tenant_id, occurred_at, id);
