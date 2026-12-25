-- M1 V006: Add indexes for audit log querying (time/target filtering) and retention cleanup.

CREATE INDEX idx_sys_audit_log_occurred_at_id
    ON sys_audit_log (occurred_at DESC, id DESC);

CREATE INDEX idx_sys_audit_log_target_time
    ON sys_audit_log (target_user_id, occurred_at DESC)
    WHERE target_user_id IS NOT NULL;
