CREATE TABLE meeting (
    id VARCHAR(36) PRIMARY KEY,
    room_name TEXT NOT NULL,
    subject TEXT NOT NULL,
    password TEXT,
    display_name TEXT,
    host_key TEXT,
    creator_id TEXT,
    ownership_source TEXT NOT NULL DEFAULT 'NATIVE',
    scheduled_start_time TIMESTAMPTZ NOT NULL,
    scheduled_end_time TIMESTAMPTZ NOT NULL,
    started_at TIMESTAMPTZ,
    ended_at TIMESTAMPTZ,
    status TEXT NOT NULL,
    join_url TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL
);
CREATE UNIQUE INDEX uk_meeting_room_name ON meeting (room_name);
CREATE INDEX idx_meeting_visible_time ON meeting (status, scheduled_start_time);

CREATE TABLE meeting_creator_recovery (
    room_name TEXT PRIMARY KEY,
    credential_hash TEXT NOT NULL
);
CREATE TABLE host_transfer_operation (
    room_name TEXT NOT NULL,
    operation_id TEXT NOT NULL,
    source_identity TEXT NOT NULL,
    target_session TEXT NOT NULL,
    room_instance TEXT NOT NULL,
    result_identity TEXT NOT NULL,
    expires_at BIGINT NOT NULL,
    PRIMARY KEY (room_name, operation_id)
);
CREATE TABLE meeting_host_authority (
    room_name TEXT PRIMARY KEY,
    state TEXT NOT NULL CHECK (state IN ('ACTIVE', 'TRANSFERRING')),
    operation_id TEXT NOT NULL
);
CREATE TABLE creator_host_reclaim (
    room_name TEXT NOT NULL,
    operation_id TEXT NOT NULL,
    expected_state TEXT NOT NULL,
    previous_operation_id TEXT,
    expected_instance TEXT,
    source_identity TEXT NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (room_name, operation_id)
);
CREATE TABLE host_transfer_recovery_audit (
    room_name TEXT NOT NULL,
    operation_id TEXT NOT NULL,
    previous_operation_id TEXT NOT NULL,
    operator_id TEXT NOT NULL,
    reason TEXT NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (room_name, operation_id)
);
CREATE TABLE meeting_banner (
    room_name TEXT PRIMARY KEY,
    visible BOOLEAN NOT NULL DEFAULT FALSE,
    text TEXT NOT NULL DEFAULT '',
    font_size INTEGER NOT NULL DEFAULT 32,
    color TEXT NOT NULL DEFAULT '#FFFFFF',
    font_family TEXT NOT NULL DEFAULT '',
    bg_color TEXT NOT NULL DEFAULT '',
    logo_url TEXT NOT NULL DEFAULT '',
    updated_at BIGINT NOT NULL DEFAULT 0
);

-- Baseline identity/session/audit contracts. Later tasks evolve these additively.
CREATE TABLE user_account (
    id UUID PRIMARY KEY,
    account TEXT NOT NULL,
    normalized_account TEXT NOT NULL,
    password_hash TEXT NOT NULL,
    english_name TEXT NOT NULL,
    chinese_name TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'DISABLED')),
    role TEXT NOT NULL DEFAULT 'USER' CHECK (role IN ('USER', 'ADMIN')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    approved_by UUID,
    approved_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX uk_user_account_normalized ON user_account (normalized_account);
CREATE TABLE user_session (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES user_account(id),
    session_id_hash TEXT NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revoked_at TIMESTAMPTZ
);
CREATE INDEX idx_user_session_user_id ON user_session (user_id);
CREATE TABLE admin_audit (
    id UUID PRIMARY KEY,
    actor_user_id UUID NOT NULL REFERENCES user_account(id),
    target_user_id UUID REFERENCES user_account(id),
    action TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    details JSONB NOT NULL DEFAULT '{}'::jsonb
);
