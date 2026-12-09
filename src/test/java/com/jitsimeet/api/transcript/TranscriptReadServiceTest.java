package com.jitsimeet.api.transcript;

import com.jitsimeet.api.domain.Meeting;
import com.jitsimeet.api.mapper.MeetingMapper;
import com.jitsimeet.api.service.HostAuthorityFence;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TranscriptReadServiceTest {
    private final MeetingMapper meetings = mock(MeetingMapper.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final HostAuthorityFence fence = mock(HostAuthorityFence.class);
    private final TranscriptReadService service = new TranscriptReadService(meetings, jdbc, fence);

    @Test
    void wrongHostKeyCannotReadTranscript() {
        when(meetings.findByRoomName("123456789")).thenReturn(Optional.of(meeting(Meeting.STATUS_RUNNING)));
        when(fence.isActive("123456789")).thenReturn(true);
        assertThrows(ResponseStatusException.class, () -> service.read("123456789", "wrong", null, 100));
        verifyNoInteractions(jdbc);
    }

    @Test
    void hostCanReadRunningTranscriptInChronologicalOrderWithBoundedLimit() {
        when(meetings.findByRoomName("123456789")).thenReturn(Optional.of(meeting(Meeting.STATUS_RUNNING)));
        when(fence.isActive("123456789")).thenReturn(true);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());

        assertTrue(service.read("123456789", "host-key", null, 900).isEmpty());
        verify(jdbc).query(contains("ORDER BY occurred_at ASC"), any(RowMapper.class),
                anyString(), isNull(), isNull(), eq(500));
    }

    @Test
    void hostCanReadEndedTranscriptDuringRetentionWindow() {
        var ended = endedMeeting();
        when(meetings.findByRoomName("123456789")).thenReturn(Optional.of(ended));
        when(fence.isActive("123456789")).thenReturn(true);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
        assertTrue(service.read("123456789", "host-key", null, 100).isEmpty());
    }

    @Test
    void endedMeetingOutsideSevenDayRetentionCannotBeRead() {
        var ended = endedMeeting();
        setEndedAt(ended, Instant.now().minusSeconds(8L * 24 * 60 * 60));
        when(meetings.findByRoomName("123456789")).thenReturn(Optional.of(ended));
        when(fence.isActive("123456789")).thenReturn(true);

        assertThrows(ResponseStatusException.class,
                () -> service.read("123456789", "host-key", null, 100));
        verifyNoInteractions(jdbc);
    }

    @Test
    void transferFenceAndClosedStatusDenyRead() {
        when(meetings.findByRoomName("123456789")).thenReturn(Optional.of(meeting(Meeting.STATUS_RUNNING)));
        when(fence.isActive("123456789")).thenReturn(false);
        assertThrows(ResponseStatusException.class, () -> service.read("123456789", "host-key", null, 100));
        verifyNoInteractions(jdbc);
    }

    private Meeting meeting(String status) {
        return new Meeting("123456789", "subject", null, null, "host-key", null,
                Instant.now().minusSeconds(60), Instant.now().plusSeconds(600), status);
    }

    private Meeting endedMeeting() {
        var ended = meeting(Meeting.STATUS_RUNNING);
        ended.end();
        return ended;
    }

    private void setEndedAt(Meeting meeting, Instant value) {
        try {
            var field = Meeting.class.getDeclaredField("endedAt");
            field.setAccessible(true);
            field.set(meeting, value);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
