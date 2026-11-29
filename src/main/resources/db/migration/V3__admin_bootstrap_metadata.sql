ALTER TABLE user_account ADD COLUMN must_change_password BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE user_account ADD COLUMN rejected_by UUID REFERENCES user_account(id);
ALTER TABLE user_account ADD COLUMN rejected_at TIMESTAMPTZ;
ALTER TABLE user_account ADD COLUMN disabled_by UUID REFERENCES user_account(id);
ALTER TABLE user_account ADD COLUMN disabled_at TIMESTAMPTZ;

CREATE TABLE admin_bootstrap_metadata (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    initialized_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    admin_user_id UUID NOT NULL REFERENCES user_account(id)
);
