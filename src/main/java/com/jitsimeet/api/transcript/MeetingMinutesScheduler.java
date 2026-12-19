package com.jitsimeet.api.transcript;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.sql.Timestamp;
import java.util.List;

@Service
public class MeetingMinutesScheduler {
    private static final Logger log = LoggerFactory.getLogger(MeetingMinutesScheduler.class);
    private final JdbcTemplate jdbc;
    private final MinutesProvider provider;
    private final boolean enabled;

    public MeetingMinutesScheduler(JdbcTemplate jdbc, MinutesProvider provider,
            @Value("${app.transcript.minutes.scheduler-enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.provider = provider;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${app.transcript.minutes.interval-ms:60000}",
            initialDelayString = "${app.transcript.minutes.initial-delay-ms:15000}")
    public void scheduledRun() { runOnce(); }

    void runOnce() {
        if (!enabled) return;
        if (!provider.isAvailable()) {
            log.info("Meeting minutes scheduler skipped: selected minutes provider is not available");
            return;
        }
        List<String> candidates = jdbc.queryForList("""
                SELECT m.room_name FROM meeting_minutes mm
                JOIN meeting m ON m.id = mm.meeting_id
                WHERE m.status = 'RUNNING' AND m.ended_at IS NULL
                  AND (m.scheduled_end_time IS NULL OR m.scheduled_end_time > CURRENT_TIMESTAMP)
                  AND mm.status <> 'PAUSED' AND mm.disclosed_at IS NOT NULL
                  AND EXISTS (SELECT 1 FROM meeting_transcript_segment s WHERE s.meeting_id = m.id
                    AND (mm.last_segment_at IS NULL OR (s.occurred_at, s.segment_id) > (mm.last_segment_at, mm.last_segment_id)))
                  AND (mm.updated_at < CURRENT_TIMESTAMP - INTERVAL '5 minutes' OR mm.version = 0)
                ORDER BY mm.updated_at ASC LIMIT 100
                """, String.class);
        for (String roomName : candidates) process(roomName);
    }

    private void process(String roomName) {
        String meetingId = jdbc.queryForObject("SELECT id FROM meeting WHERE room_name = ?", String.class, roomName);
        if (meetingId == null) return;
        List<MinutesInput> claimedState = jdbc.query("""
                UPDATE meeting_minutes SET processing = TRUE, processing_at = CURRENT_TIMESTAMP, status = 'RUNNING',
                  processing_generation = processing_generation + 1
                WHERE meeting_id = ? AND status <> 'PAUSED' AND disclosed_at IS NOT NULL
                  AND (processing_at IS NULL OR processing_at < CURRENT_TIMESTAMP - INTERVAL '2 minutes')
                RETURNING content, version, last_segment_at, last_segment_id, processing_generation
                """, (rs, row) -> new MinutesInput(rs.getString("content"), rs.getLong("version"),
                instant(rs, "last_segment_at"), rs.getString("last_segment_id"),
                rs.getLong("processing_generation")), meetingId);
        if (claimedState.isEmpty()) return;
        MinutesInput state = claimedState.get(0);
        try {
            provider.setMeetingId(roomName);
            List<TranscriptInput> segments = jdbc.query("""
                    WITH ordered AS (
                      SELECT occurred_at, segment_id, text_body,
                        SUM(char_length(text_body) + 1) OVER (ORDER BY occurred_at, segment_id) AS cumulative_chars
                      FROM meeting_transcript_segment
                      WHERE meeting_id = ? AND (CAST(? AS TIMESTAMPTZ) IS NULL
                        OR (occurred_at, segment_id) > (CAST(? AS TIMESTAMPTZ), CAST(? AS VARCHAR)))
                    )
                    SELECT occurred_at, segment_id, text_body FROM ordered
                    WHERE cumulative_chars <= 60000 OR cumulative_chars - char_length(text_body) - 1 = 0
                    ORDER BY occurred_at ASC, segment_id ASC LIMIT 1000
                    """, (rs, row) -> new TranscriptInput(instant(rs, "occurred_at"),
                    rs.getString("segment_id"), rs.getString("text_body")),
                    meetingId, timestamp(state.lastSegmentAt()), timestamp(state.lastSegmentAt()), state.lastSegmentId());
            if (segments.isEmpty()) {
                releaseClaim(meetingId, state.processingGeneration());
                return;
            }
            TranscriptInput highWater = segments.get(segments.size() - 1);
            String delta = segments.stream().map(TranscriptInput::text).reduce((a, b) -> a + "\n" + b).orElse("");
            String updated = provider.summarize(delta, state.content());
            int committed = jdbc.update("""
                    UPDATE meeting_minutes SET content = ?, version = version + 1, status = 'IDLE', updated_at = ?,
                      last_segment_at = ?, last_segment_id = ?, last_error_code = NULL, processing = FALSE, processing_at = NULL
                    WHERE meeting_id = ? AND version = ? AND processing_generation = ?
                      AND processing = TRUE AND status <> 'PAUSED' AND disclosed_at IS NOT NULL
                    """, updated, Timestamp.from(Instant.now()), Timestamp.from(highWater.timestamp()), highWater.segmentId(), meetingId,
                    state.version(), state.processingGeneration());
            if (committed == 0) {
                releaseClaim(meetingId, state.processingGeneration());
                log.info("Minutes result discarded because meeting state changed");
            } else {
                jdbc.update("INSERT INTO meeting_minutes_stage (meeting_id, version, summary) VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
                        meetingId, state.version() + 1, updated);
                log.info("Meeting minutes updated for room {} (version {})", roomName, state.version() + 1);
            }
        } catch (RuntimeException error) {
            provider.setMeetingId(null);
            String code = error instanceof BailianMinutesClient.ProviderException providerError
                    ? providerError.code() : error instanceof IndependentAiClient.ProviderException providerError
                    ? providerError.code() : "SUMMARY_FAILED";
            jdbc.update("""
                    UPDATE meeting_minutes SET status = CASE WHEN status = 'PAUSED' THEN status ELSE 'FAILED' END,
                      last_error_code = ?, processing = FALSE, processing_at = NULL
                    WHERE meeting_id = ? AND processing = TRUE AND processing_generation = ?
                    """, code, meetingId, state.processingGeneration());
            if (error instanceof org.springframework.dao.DataAccessException dataError
                    && dataError.getCause() instanceof java.sql.SQLException sqlError) {
                log.warn("Meeting minutes update failed: {} ({}, SQLState {})", code,
                        sqlError.getClass().getSimpleName(), sqlError.getSQLState());
            } else {
                log.warn("Meeting minutes update failed: {} ({})", code, error.getClass().getSimpleName());
            }
        }
        finally { provider.setMeetingId(null); }
    }

    private void releaseClaim(String meetingId, long generation) {
        jdbc.update("""
                UPDATE meeting_minutes SET processing = FALSE, processing_at = NULL,
                  status = CASE WHEN status = 'RUNNING' THEN 'IDLE' ELSE status END
                WHERE meeting_id = ? AND processing = TRUE AND processing_generation = ?
                """,
                meetingId, generation);
    }

    private static Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static Timestamp timestamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    record MinutesInput(String content, long version, Instant lastSegmentAt, String lastSegmentId, long processingGeneration) { }
    record TranscriptInput(Instant timestamp, String segmentId, String text) { }
}
