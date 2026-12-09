CREATE TABLE meeting_transcript_segment (
    meeting_id VARCHAR(36) NOT NULL REFERENCES meeting(id) ON DELETE CASCADE,
    meeting_instance_id VARCHAR(128) NOT NULL,
    segment_id VARCHAR(128) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    room_name TEXT NOT NULL,
    text_body TEXT NOT NULL,
    speaker_id VARCHAR(256),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (meeting_id, meeting_instance_id, segment_id)
);
CREATE INDEX idx_meeting_transcript_expiry ON meeting_transcript_segment (meeting_id, created_at);

CREATE TABLE meeting_minutes (
    meeting_id VARCHAR(36) PRIMARY KEY REFERENCES meeting(id) ON DELETE CASCADE,
    content TEXT NOT NULL DEFAULT '',
    version BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(32) NOT NULL DEFAULT 'IDLE',
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error_code VARCHAR(64)
);
