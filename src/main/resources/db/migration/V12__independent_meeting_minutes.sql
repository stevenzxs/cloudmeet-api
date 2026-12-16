CREATE TABLE meeting_minutes_stage (
    meeting_id VARCHAR(36) NOT NULL REFERENCES meeting(id) ON DELETE CASCADE,
    version BIGINT NOT NULL,
    summary TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (meeting_id, version)
);

CREATE TABLE meeting_minutes_final (
    meeting_id VARCHAR(36) NOT NULL REFERENCES meeting(id) ON DELETE CASCADE,
    idempotency_key VARCHAR(128) NOT NULL,
    title TEXT NOT NULL DEFAULT '',
    summary TEXT NOT NULL,
    decisions JSONB NOT NULL DEFAULT '[]'::jsonb,
    risks JSONB NOT NULL DEFAULT '[]'::jsonb,
    todos JSONB NOT NULL DEFAULT '[]'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (meeting_id, idempotency_key)
);
