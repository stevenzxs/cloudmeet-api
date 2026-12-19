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
                SELECT content, version, status, updated_at, last_error_code, disclosed_at, last_segment_at
                FROM meeting_minutes WHERE meeting_id = ?
                """, stateMapper(), meeting.getId());
        return rows.isEmpty() ? new MinutesState("", 0, "PAUSED", null, null, null, null) : rows.get(0);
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

    public MinutesDownload downloadMarkdown(String roomName, String hostKey) {
        return downloadMarkdown(roomName, hostKey, null);
    }

    public MinutesDownload downloadMarkdown(String roomName, String hostKey, com.jitsimeet.api.auth.UserAccount user) {
        Meeting meeting = authorizeDownload(roomName, hostKey, user);
        List<String> rows = jdbc.query("""
                SELECT title, summary, decisions::text, risks::text, todos::text, created_at
                FROM meeting_minutes_final WHERE meeting_id = ? ORDER BY created_at DESC LIMIT 1
                """, (rs, row) -> {
            String title = rs.getString("title");
            String createdAt = rs.getObject("created_at", OffsetDateTime.class).toString();
            StringBuilder md = new StringBuilder();
            md.append("# ").append(heading(title, meeting)).append("\n\n")
                    .append("- 会议号：").append(roomName).append("\n")
                    .append("- 生成时间：").append(createdAt).append("\n\n")
                    .append("## 会议纪要\n\n").append(rs.getString("summary")).append("\n\n");
            appendList(md, "关键决议", rs.getString("decisions"));
            appendList(md, "风险与关注", rs.getString("risks"));
            appendTodos(md, rs.getString("todos"));
            return md.toString();
        }, meeting.getId());
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Minutes not generated");
        return new MinutesDownload("meeting-minutes-" + roomName + ".md", rows.get(0));
    }

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    private static String heading(String title, Meeting meeting) {
        if (title != null && !title.isBlank()) return title.trim();
        String subject = meeting.getSubject();
        return subject == null || subject.isBlank() ? "会议纪要" : subject.trim();
    }

    private static void appendList(StringBuilder md, String heading, String jsonArray) {
        try {
            var items = JSON.readTree(jsonArray);
            if (!items.isArray() || items.isEmpty()) return;
            md.append("## ").append(heading).append("\n\n");
            for (var item : items) {
                if (!item.asText().isBlank()) md.append("- ").append(item.asText().replace('\n', ' ')).append("\n");
            }
            md.append("\n");
        } catch (Exception ignored) { }
    }

    private static void appendTodos(StringBuilder md, String jsonArray) {
        try {
            var items = JSON.readTree(jsonArray);
            if (!items.isArray() || items.isEmpty()) return;
            md.append("## 待办事项\n\n");
            for (var item : items) {
                String text = item.isTextual() ? item.asText() : item.path("text").asText(item.path("content").asText(""));
                if (text.isBlank()) continue;
                String owner = item.path("owner").asText("");
                String due = item.path("dueDate").asText(item.path("due").asText(""));
                md.append("- [ ] ").append(text.replace('\n', ' '));
                if (!owner.isBlank()) md.append("（负责人：").append(owner).append("）");
                if (!due.isBlank()) md.append("（截止：").append(due).append("）");
                md.append("\n");
            }
            md.append("\n");
        } catch (Exception ignored) { }
    }

    public record MinutesDownload(String filename, String markdown) { }

    public void recordParticipantDisclosure(String roomName, String hostKey) {
        Meeting meeting = authorize(roomName, hostKey, true);
        jdbc.update("""
                INSERT INTO meeting_minutes (meeting_id, content, version, status, updated_at, disclosed_at)
                VALUES (?, '', 0, 'PAUSED', ?, ?)
                ON CONFLICT (meeting_id) DO UPDATE SET disclosed_at = COALESCE(meeting_minutes.disclosed_at, EXCLUDED.disclosed_at)
                """, meeting.getId(), Timestamp.from(Instant.now()), Timestamp.from(Instant.now()));
    }

    private Meeting authorizeDownload(String roomName, String hostKey, com.jitsimeet.api.auth.UserAccount user) {
        if (roomName == null || !roomName.matches("\\d{9}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        Meeting meeting = meetings.findByRoomName(roomName)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        boolean admin = user != null && user.getRole() == com.jitsimeet.api.auth.UserRole.ADMIN;
        boolean creator = user != null && user.getId() != null
                && user.getId().toString().equals(meeting.getCreatorId());
        if (admin || creator) return meeting;
        return authorize(roomName, hostKey, false);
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
                instant(rs, "updated_at"), rs.getString("last_error_code"), instant(rs, "disclosed_at"),
                instant(rs, "last_segment_at"));
    }

    private static Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    public record MinutesState(String content, long version, String status, Instant updatedAt, String lastErrorCode,
            Instant disclosedAt, Instant lastSegmentAt) {
        public MinutesState(String content, long version, String status, Instant updatedAt, String lastErrorCode, Instant disclosedAt) {
            this(content, version, status, updatedAt, lastErrorCode, disclosedAt, null);
        }
    }
}
