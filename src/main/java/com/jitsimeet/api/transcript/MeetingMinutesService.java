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
import java.sql.Timestamp;
import java.util.List;

@Service
public class MeetingMinutesService {
    private final MeetingMapper meetings;
    private final JdbcTemplate jdbc;
    private final HostAuthorityFence fence;

    public MeetingMinutesService(MeetingMapper meetings, JdbcTemplate jdbc, HostAuthorityFence fence) {
        this.meetings = meetings;
        this.jdbc = jdbc;
        this.fence = fence;
    }

    public MinutesState read(String roomName, String hostKey) {
        Meeting meeting = authorize(roomName, hostKey, false);
        List<MinutesState> rows = jdbc.query("""
                SELECT content, version, status, updated_at, last_error_code, disclosed_at
                FROM meeting_minutes WHERE meeting_id = ?
                """, stateMapper(), meeting.getId());
        return rows.isEmpty() ? new MinutesState("", 0, "PAUSED", null, null, null) : rows.get(0);
    }

    public MinutesState setSummaryEnabled(String roomName, String hostKey, boolean enabled) {
        Meeting meeting = authorize(roomName, hostKey, true);
        if (enabled) {
            Boolean disclosed = jdbc.queryForObject(
                    "SELECT disclosed_at IS NOT NULL FROM meeting_minutes WHERE meeting_id = ?",
                    Boolean.class, meeting.getId());
            if (!Boolean.TRUE.equals(disclosed)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Participant disclosure required");
            }
        }
        String status = enabled ? "IDLE" : "PAUSED";
        jdbc.update("""
                INSERT INTO meeting_minutes (meeting_id, content, version, status, updated_at)
                VALUES (?, '', 0, ?, ?)
                ON CONFLICT (meeting_id) DO UPDATE SET status = EXCLUDED.status, updated_at = EXCLUDED.updated_at,
                  processing = CASE WHEN EXCLUDED.status = 'PAUSED' THEN FALSE ELSE meeting_minutes.processing END,
                  processing_at = CASE WHEN EXCLUDED.status = 'PAUSED' THEN NULL ELSE meeting_minutes.processing_at END,
                  processing_generation = CASE WHEN EXCLUDED.status = 'PAUSED'
                    THEN meeting_minutes.processing_generation + 1 ELSE meeting_minutes.processing_generation END
                """, meeting.getId(), status, Timestamp.from(Instant.now()));
        return read(roomName, hostKey);
    }

    public void recordParticipantDisclosure(String roomName, String hostKey) {
        Meeting meeting = authorize(roomName, hostKey, true);
        jdbc.update("""
                INSERT INTO meeting_minutes (meeting_id, content, version, status, updated_at, disclosed_at)
                VALUES (?, '', 0, 'PAUSED', ?, ?)
                ON CONFLICT (meeting_id) DO UPDATE SET disclosed_at = COALESCE(meeting_minutes.disclosed_at, EXCLUDED.disclosed_at)
                """, meeting.getId(), Timestamp.from(Instant.now()), Timestamp.from(Instant.now()));
    }

    private Meeting authorize(String roomName, String hostKey, boolean requireRunning) {
        if (roomName == null || !roomName.matches("\\d{9}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        Meeting meeting = meetings.findByRoomName(roomName)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        boolean running = Meeting.STATUS_RUNNING.equals(meeting.getStatus())
                && (meeting.getScheduledEndTime() == null || meeting.getScheduledEndTime().isAfter(Instant.now()));
        boolean retainedEnded = Meeting.STATUS_ENDED.equals(meeting.getStatus()) && meeting.getEndedAt() != null
                && meeting.getEndedAt().isAfter(Instant.now().minusSeconds(7 * 24 * 60 * 60));
        if (!fence.isActive(roomName) || !matchesHostKey(meeting.getHostKey(), hostKey)
                || (requireRunning ? !running : (!running && !retainedEnded))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        return meeting;
    }

    private boolean matchesHostKey(String expected, String provided) {
        if (expected == null || expected.isBlank() || provided == null || provided.length() > 256) return false;
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), provided.getBytes(StandardCharsets.UTF_8));
    }

    private RowMapper<MinutesState> stateMapper() {
        return (rs, row) -> new MinutesState(rs.getString("content"), rs.getLong("version"), rs.getString("status"),
                instant(rs, "updated_at"), rs.getString("last_error_code"), instant(rs, "disclosed_at"));
    }

    private static Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    public record MinutesState(String content, long version, String status, Instant updatedAt, String lastErrorCode, Instant disclosedAt) { }
}
