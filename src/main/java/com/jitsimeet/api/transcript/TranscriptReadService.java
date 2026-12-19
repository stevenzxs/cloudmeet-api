package com.jitsimeet.api.transcript;

import com.jitsimeet.api.domain.Meeting;
import com.jitsimeet.api.mapper.MeetingMapper;
import com.jitsimeet.api.service.HostAuthorityFence;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

@Service
public class TranscriptReadService {
    private static final int MAX_LIMIT = 500;
    private final MeetingMapper meetings;
    private final JdbcTemplate jdbc;
    private final HostAuthorityFence fence;

    public TranscriptReadService(MeetingMapper meetings, JdbcTemplate jdbc, HostAuthorityFence fence) {
        this.meetings = meetings;
        this.jdbc = jdbc;
        this.fence = fence;
    }

    public List<TranscriptSegment> read(String roomName, String hostKey, Instant after, int requestedLimit) {
        if (roomName == null || !roomName.matches("\\d{9}") || requestedLimit < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Meeting meeting = meetings.findByRoomName(roomName)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Instant now = Instant.now();
        boolean running = Meeting.STATUS_RUNNING.equals(meeting.getStatus())
                && (meeting.getScheduledEndTime() == null || meeting.getScheduledEndTime().isAfter(now));
        boolean retainedEnded = Meeting.STATUS_ENDED.equals(meeting.getStatus()) && meeting.getEndedAt() != null
                && !meeting.getEndedAt().isBefore(now.minusSeconds(7 * 24 * 60 * 60));
        if (!fence.isActive(roomName) || !matchesHostKey(meeting.getHostKey(), hostKey)
                || (!running && !retainedEnded)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return jdbc.query("""
                SELECT occurred_at, text_body, speaker_id, speaker_name
                FROM meeting_transcript_segment
                WHERE meeting_id = ? AND (CAST(? AS TIMESTAMPTZ) IS NULL OR occurred_at > CAST(? AS TIMESTAMPTZ))
                ORDER BY occurred_at ASC, segment_id ASC
                LIMIT ?
                """, (RowMapper<TranscriptSegment>) (rs, row) -> new TranscriptSegment(
                rs.getObject("occurred_at", OffsetDateTime.class).toInstant(), rs.getString("text_body"),
                rs.getString("speaker_id"), rs.getString("speaker_name")),
                meeting.getId(), after, after, Math.min(requestedLimit, MAX_LIMIT));
    }

    private boolean matchesHostKey(String expected, String provided) {
        if (expected == null || expected.isBlank() || provided == null || provided.length() > 256) return false;
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), provided.getBytes(StandardCharsets.UTF_8));
    }

    public record TranscriptSegment(Instant timestamp, String text, String speakerId, String speakerName) {
        public TranscriptSegment(Instant timestamp, String text, String speakerId) {
            this(timestamp, text, speakerId, null);
        }
    }
}
