-- Admin console: allow hard-deleting users while preserving audit history,
-- and persist service watchdog status/restart counts.

ALTER TABLE admin_audit ALTER COLUMN actor_user_id DROP NOT NULL;
ALTER TABLE admin_audit DROP CONSTRAINT admin_audit_actor_user_id_fkey;
ALTER TABLE admin_audit ADD CONSTRAINT admin_audit_actor_user_id_fkey
    FOREIGN KEY (actor_user_id) REFERENCES user_account(id) ON DELETE SET NULL;
ALTER TABLE admin_audit DROP CONSTRAINT admin_audit_target_user_id_fkey;
ALTER TABLE admin_audit ADD CONSTRAINT admin_audit_target_user_id_fkey
    FOREIGN KEY (target_user_id) REFERENCES user_account(id) ON DELETE SET NULL;

CREATE TABLE service_status (
    name TEXT PRIMARY KEY,
    status TEXT NOT NULL DEFAULT 'UNKNOWN' CHECK (status IN ('UP', 'DOWN', 'UNKNOWN')),
    last_check_at TIMESTAMPTZ,
    last_uptime_seconds BIGINT,
    restart_count BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
