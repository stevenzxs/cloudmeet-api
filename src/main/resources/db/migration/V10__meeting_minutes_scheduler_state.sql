ALTER TABLE meeting_minutes ADD COLUMN last_segment_at TIMESTAMPTZ;
ALTER TABLE meeting_minutes ADD COLUMN last_segment_id VARCHAR(128);
ALTER TABLE meeting_minutes ADD COLUMN processing BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE meeting_minutes ADD COLUMN processing_at TIMESTAMPTZ;
ALTER TABLE meeting_minutes ADD COLUMN processing_generation BIGINT NOT NULL DEFAULT 0;
