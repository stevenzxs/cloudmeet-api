-- Admin console follow-up: the remaining user_account references must not block user deletion.
-- rejected_by/disabled_by and bootstrap metadata point at admins who may later be deleted.

ALTER TABLE user_account DROP CONSTRAINT user_account_rejected_by_fkey;
ALTER TABLE user_account ADD CONSTRAINT user_account_rejected_by_fkey
    FOREIGN KEY (rejected_by) REFERENCES user_account(id) ON DELETE SET NULL;
ALTER TABLE user_account DROP CONSTRAINT user_account_disabled_by_fkey;
ALTER TABLE user_account ADD CONSTRAINT user_account_disabled_by_fkey
    FOREIGN KEY (disabled_by) REFERENCES user_account(id) ON DELETE SET NULL;

ALTER TABLE admin_bootstrap_metadata ALTER COLUMN admin_user_id DROP NOT NULL;
ALTER TABLE admin_bootstrap_metadata DROP CONSTRAINT admin_bootstrap_metadata_admin_user_id_fkey;
ALTER TABLE admin_bootstrap_metadata ADD CONSTRAINT admin_bootstrap_metadata_admin_user_id_fkey
    FOREIGN KEY (admin_user_id) REFERENCES user_account(id) ON DELETE SET NULL;
