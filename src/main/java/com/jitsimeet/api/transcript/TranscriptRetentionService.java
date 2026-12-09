package com.jitsimeet.api.transcript;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.sql.Timestamp;

@Service
public class TranscriptRetentionService {
    private final JdbcTemplate jdbc;

    public TranscriptRetentionService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "${app.transcript.cleanup-interval-ms:3600000}", initialDelayString = "${app.transcript.cleanup-initial-delay-ms:60000}")
    public void cleanupExpiredSegments() {
        deleteExpiredSegments(Instant.now());
    }

    int deleteExpiredSegments(Instant now) {
        return jdbc.update("""
                DELETE FROM meeting_transcript_segment segment
                USING meeting meeting
                WHERE segment.meeting_id = meeting.id
                  AND meeting.ended_at IS NOT NULL
                  AND meeting.ended_at <= (?::TIMESTAMPTZ - INTERVAL '7 days')
                """, Timestamp.from(now));
    }
}
