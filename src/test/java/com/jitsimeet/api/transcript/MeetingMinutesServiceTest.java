package com.jitsimeet.api.transcript;

import com.jitsimeet.api.domain.Meeting;
import com.jitsimeet.api.mapper.MeetingMapper;
import com.jitsimeet.api.service.HostAuthorityFence;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MeetingMinutesServiceTest {
    private final MeetingMapper meetings = mock(MeetingMapper.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final HostAuthorityFence fence = mock(HostAuthorityFence.class);
    private final MeetingMinutesService service = new MeetingMinutesService(meetings, jdbc, fence);

    @Test
    void hostCanReadMinutesState() {
        authorize(Meeting.STATUS_RUNNING);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(java.util.List.of(new MeetingMinutesService.MinutesState("", 0, "PAUSED", null, null, Instant.now())));

        var state = service.read("123456789", "host-key");

        assertEquals("PAUSED", state.status());
        verify(jdbc).query(contains("meeting_minutes"), any(RowMapper.class), any(Object[].class));
    }

    @Test
    void hostCanPauseAndResumeSummaryWithoutChangingTranscription() {
        authorize(Meeting.STATUS_RUNNING);
        when(jdbc.queryForObject(contains("disclosed_at IS NOT NULL"), eq(Boolean.class), anyString())).thenReturn(true);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(java.util.List.of(new MeetingMinutesService.MinutesState("", 0, "PAUSED", null, null, Instant.now())));

        var state = service.setSummaryEnabled("123456789", "host-key", false);

        assertEquals("PAUSED", state.status());
        verify(jdbc).update(contains("INSERT INTO meeting_minutes"), anyString(), eq("PAUSED"), any(java.sql.Timestamp.class));
    }

    @Test
    void summaryCannotResumeUntilHostRecordsParticipantDisclosure() {
        authorize(Meeting.STATUS_RUNNING);
        when(jdbc.queryForObject(contains("disclosed_at IS NOT NULL"), eq(Boolean.class), anyString())).thenReturn(false);

        assertThrows(ResponseStatusException.class,
                () -> service.setSummaryEnabled("123456789", "host-key", true));

        verify(jdbc, never()).update(contains("INSERT INTO meeting_minutes"), any(), any(), any());
    }

    @Test
    void hostCanRecordParticipantDisclosureForThisMeeting() {
        authorize(Meeting.STATUS_RUNNING);

        service.recordParticipantDisclosure("123456789", "host-key");

        verify(jdbc).update(contains("disclosed_at = COALESCE(meeting_minutes.disclosed_at, EXCLUDED.disclosed_at)"),
                anyString(), any(java.sql.Timestamp.class), any(java.sql.Timestamp.class));
    }

    @Test
    void invalidHostCannotChangeSummaryState() {
        authorize(Meeting.STATUS_RUNNING);

        assertThrows(ResponseStatusException.class,
                () -> service.setSummaryEnabled("123456789", "wrong", false));

        verifyNoInteractions(jdbc);
    }

    @Test
    void endedMeetingCannotChangeSummaryState() {
        authorize(Meeting.STATUS_ENDED);

        assertThrows(ResponseStatusException.class,
                () -> service.setSummaryEnabled("123456789", "host-key", true));

        verifyNoInteractions(jdbc);
    }

    @Test
    void endedMeetingOutsideRetentionCannotReadMinutes() {
        var meeting = new Meeting("123456789", "subject", null, null, "host-key", null,
                Instant.now().minusSeconds(8L * 24 * 60 * 60), Instant.now().minusSeconds(8L * 24 * 60 * 60), Meeting.STATUS_RUNNING);
        meeting.end();
        try {
            var field = Meeting.class.getDeclaredField("endedAt");
            field.setAccessible(true);
            field.set(meeting, Instant.now().minusSeconds(8L * 24 * 60 * 60));
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
        when(meetings.findByRoomName("123456789")).thenReturn(Optional.of(meeting));
        when(fence.isActive("123456789")).thenReturn(true);

        assertThrows(ResponseStatusException.class, () -> service.read("123456789", "host-key"));
        verifyNoInteractions(jdbc);
    }

    @Test
    void hostCanDownloadFinalMinutesMarkdown() {
        authorize(Meeting.STATUS_ENDED);
        when(jdbc.query(contains("meeting_minutes_final"), any(RowMapper.class), any(Object[].class)))
                .thenReturn(java.util.List.of("# 项目周会\n\n- 会议号：123456789\n\n## 会议纪要\n\n已完成联调。\n"));

        var file = service.downloadMarkdown("123456789", "host-key");

        assertEquals("meeting-minutes-123456789.md", file.filename());
        assertTrue(file.markdown().contains("已完成联调"));
    }

    @Test
    void downloadFailsWithConflictWhenFinalMinutesMissing() {
        authorize(Meeting.STATUS_ENDED);
        when(jdbc.query(contains("meeting_minutes_final"), any(RowMapper.class), any(Object[].class)))
                .thenReturn(java.util.List.of());

        var error = assertThrows(ResponseStatusException.class,
                () -> service.downloadMarkdown("123456789", "host-key"));
        assertEquals(409, error.getStatusCode().value());
    }

    @Test
    void downloadRejectsWrongHostKey() {
        authorize(Meeting.STATUS_ENDED);

        assertThrows(ResponseStatusException.class,
                () -> service.downloadMarkdown("123456789", "wrong"));
        verifyNoInteractions(jdbc);
    }

    @Test
    void creatorAndAdminCanDownloadWithoutLocalHostKey() {
        var account = new com.jitsimeet.api.auth.UserAccount();
        var userId = java.util.UUID.randomUUID();
        account.setId(userId);
        account.setRole(com.jitsimeet.api.auth.UserRole.USER);
        var creatorMeeting = new Meeting("123456789", "subject", null, null, "host-key", null,
                Instant.now().minusSeconds(60), Instant.now().plusSeconds(600), Meeting.STATUS_ENDED);
        creatorMeeting.end();
        try {
            var field = Meeting.class.getDeclaredField("creatorId");
            field.setAccessible(true);
            field.set(creatorMeeting, userId.toString());
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
        when(meetings.findByRoomName("123456789")).thenReturn(Optional.of(creatorMeeting));
        when(jdbc.query(contains("meeting_minutes_final"), any(RowMapper.class), any(Object[].class)))
                .thenReturn(java.util.List.of("# 纪要"));

        assertEquals("meeting-minutes-123456789.md", service.downloadMarkdown("123456789", null, account).filename());

        account.setRole(com.jitsimeet.api.auth.UserRole.ADMIN);
        account.setId(java.util.UUID.randomUUID());
        assertEquals("meeting-minutes-123456789.md", service.downloadMarkdown("123456789", null, account).filename());
    }

    private void authorize(String status) {
        var meeting = new Meeting("123456789", "subject", null, null, "host-key", null,
                Instant.now().minusSeconds(60), Instant.now().plusSeconds(600), status);
        if (Meeting.STATUS_ENDED.equals(status)) meeting.end();
        when(meetings.findByRoomName("123456789")).thenReturn(Optional.of(meeting));
        when(fence.isActive("123456789")).thenReturn(true);
    }
}
