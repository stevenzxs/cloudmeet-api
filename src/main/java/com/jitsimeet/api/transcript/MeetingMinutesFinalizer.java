package com.jitsimeet.api.transcript;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

@Service
public class MeetingMinutesFinalizer {
    private static final Logger log = LoggerFactory.getLogger(MeetingMinutesFinalizer.class);
    private final JdbcTemplate jdbc;
    private final MinutesProvider provider;
    private final ObjectMapper json = new ObjectMapper();
    private final boolean enabled;

    public MeetingMinutesFinalizer(JdbcTemplate jdbc, MinutesProvider provider,
            @org.springframework.beans.factory.annotation.Value("${app.transcript.minutes.finalizer-enabled:true}") boolean enabled) {
        this.jdbc = jdbc; this.provider = provider; this.enabled = enabled;
    }

    /**
     * Retries recently ended meetings whose formal minutes were never generated
     * (e.g. feature was disabled at meeting end, restart, or transient LLM error).
     */
    @org.springframework.scheduling.annotation.Scheduled(
            fixedDelayString = "${app.transcript.minutes.backfill-interval-ms:300000}",
            initialDelayString = "${app.transcript.minutes.backfill-initial-delay-ms:30000}")
    public void backfillMissingFinalMinutes() {
        if (!enabled || !provider.isAvailable()) return;
        List<String> candidates = jdbc.queryForList("""
                SELECT mm.meeting_id FROM meeting_minutes mm
                JOIN meeting m ON m.id = mm.meeting_id
                WHERE m.status = 'ENDED' AND m.ended_at > CURRENT_TIMESTAMP - INTERVAL '7 days'
                  AND mm.disclosed_at IS NOT NULL AND mm.status IN ('IDLE', 'FAILED')
                  AND (mm.processing_at IS NULL OR mm.processing_at < CURRENT_TIMESTAMP - INTERVAL '5 minutes')
                  AND NOT EXISTS (SELECT 1 FROM meeting_minutes_final f WHERE f.meeting_id = mm.meeting_id)
                  AND EXISTS (SELECT 1 FROM meeting_transcript_segment s WHERE s.meeting_id = mm.meeting_id)
                ORDER BY m.ended_at DESC LIMIT 5
                """, String.class);
        for (String meetingId : candidates) {
            try {
                finalizeMeeting(meetingId);
            } catch (Exception error) {
                log.warn("Backfill final minutes failed for meeting {} ({})", meetingId, error.getClass().getSimpleName());
            }
        }
    }

    public void finalizeMeeting(String meetingId) {
        if (!enabled || !provider.isAvailable()) return;
        List<String> claims = jdbc.queryForList("""
                UPDATE meeting_minutes SET status = 'FINALIZING', processing = TRUE, processing_at = CURRENT_TIMESTAMP,
                  processing_generation = processing_generation + 1
                WHERE meeting_id = ? AND disclosed_at IS NOT NULL AND status IN ('IDLE', 'FAILED')
                  AND NOT EXISTS (SELECT 1 FROM meeting_minutes_final f WHERE f.meeting_id = meeting_minutes.meeting_id)
                  AND (processing_at IS NULL OR processing_at < CURRENT_TIMESTAMP - INTERVAL '2 minutes')
                RETURNING CAST(processing_generation AS VARCHAR)
                """, String.class, meetingId);
        if (claims.isEmpty()) return;
        long generation = Long.parseLong(claims.get(0));
        try {
            List<String> segments = jdbc.queryForList("SELECT text_body FROM meeting_transcript_segment WHERE meeting_id = ? ORDER BY occurred_at, segment_id", String.class, meetingId);
            if (segments.isEmpty()) { fail(meetingId, generation, "EMPTY_TRANSCRIPT"); return; }
            long totalChars = segments.stream().mapToLong(String::length).sum() + Math.max(0, segments.size() - 1);
            if (totalChars > 120_000) { fail(meetingId, generation, "INPUT_TOO_LARGE"); return; }
            String transcript = String.join("\n", segments);
            String roomName = jdbc.queryForObject("SELECT room_name FROM meeting WHERE id = ?", String.class, meetingId);
            long externalMeetingId = IndependentAiClient.requireNumericId(roomName);
            FinalMinutes result = provider.generateFinal(transcript, Long.toString(externalMeetingId));
            String decisions = json.writeValueAsString(result.decisions());
            String risks = json.writeValueAsString(result.risks());
            String todos = json.writeValueAsString(result.todos());
            String content = result.summary();
            int inserted = jdbc.update("""
                    INSERT INTO meeting_minutes_final(meeting_id,idempotency_key,title,summary,decisions,risks,todos)
                    SELECT ?, ?, ?, ?, CAST(? AS JSONB), CAST(? AS JSONB), CAST(? AS JSONB)
                    WHERE EXISTS (SELECT 1 FROM meeting_minutes WHERE meeting_id = ? AND processing_generation = ? AND status = 'FINALIZING' AND disclosed_at IS NOT NULL)
                    ON CONFLICT (meeting_id,idempotency_key) DO NOTHING
                    """, meetingId, "meeting-end:" + meetingId, result.title(), content, decisions, risks, todos, meetingId, generation);
            if (inserted > 0) jdbc.update("""
                    UPDATE meeting_minutes SET content = ?, version = version + 1, status = 'IDLE', updated_at = ?,
                    processing = FALSE, processing_at = NULL, last_error_code = NULL
                    WHERE meeting_id = ? AND processing_generation = ? AND status = 'FINALIZING'""",
                    content, Timestamp.from(Instant.now()), meetingId, generation);
        } catch (Exception error) {
            String code = error instanceof IndependentAiClient.ProviderException providerError ? providerError.code()
                    : error instanceof BailianMinutesClient.ProviderException bailianError ? bailianError.code()
                    : "FINALIZE_FAILED";
            fail(meetingId, generation, code);
            log.warn("Final meeting minutes failed: {} ({})", code, error.getClass().getSimpleName());
        }
    }
    private void fail(String meetingId, long generation, String code) {
        jdbc.update("UPDATE meeting_minutes SET status='FAILED', last_error_code=?, processing=FALSE, processing_at=NULL WHERE meeting_id=? AND processing_generation=? AND status='FINALIZING'",
                code, meetingId, generation);
    }
}
