package com.jitsimeet.api.transcript;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;
import java.time.Instant;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MeetingMinutesSchedulerTest {
    @Test
    void schedulerDoesNotQueryOrCallProviderWhenDisabled() {
        var jdbc = mock(JdbcTemplate.class);
        var provider = mock(DeepSeekMinutesClient.class);
        var scheduler = new MeetingMinutesScheduler(jdbc, provider, false);

        scheduler.runOnce();

        verifyNoInteractions(jdbc, provider);
    }

    @Test
    void emptyTranscriptDeltaReleasesClaimAndRestoresIdleStatus() {
        var jdbc = mock(JdbcTemplate.class);
        var provider = mock(DeepSeekMinutesClient.class);
        when(provider.isAvailable()).thenReturn(true);
        when(jdbc.queryForList(anyString(), eq(String.class))).thenReturn(List.of("123456789"));
        when(jdbc.queryForObject(anyString(), eq(String.class), eq("123456789"))).thenReturn("meeting-id");
        when(jdbc.query(anyString(), any(RowMapper.class), eq("meeting-id")))
                .thenReturn(List.of(new MeetingMinutesScheduler.MinutesInput("", 0, null, null, 1)))
                .thenReturn(List.of());
        when(jdbc.update(contains("UPDATE meeting_minutes SET processing = TRUE"), eq("meeting-id"))).thenReturn(1);

        new MeetingMinutesScheduler(jdbc, provider, true).runOnce();

        verify(jdbc).update(contains("status = CASE WHEN status = 'RUNNING' THEN 'IDLE'"), eq("meeting-id"), eq(1L));
        verify(provider, never()).summarize(anyString(), anyString());
    }

    @Test
    void providerFailureDoesNotAdvanceTranscriptCursorOrReplaceMinutes() {
        var jdbc = mock(JdbcTemplate.class);
        var provider = mock(DeepSeekMinutesClient.class);
        when(provider.isAvailable()).thenReturn(true);
        when(provider.summarize("new transcript", "existing minutes"))
                .thenThrow(new DeepSeekMinutesClient.ProviderException("HTTP_503"));
        when(jdbc.queryForList(anyString(), eq(String.class))).thenReturn(List.of("123456789"));
        when(jdbc.queryForObject(anyString(), eq(String.class), eq("123456789"))).thenReturn("meeting-id");
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(new MeetingMinutesScheduler.MinutesInput("existing minutes", 4, null, null, 1)))
                .thenReturn(List.of(new MeetingMinutesScheduler.TranscriptInput(Instant.parse("2026-12-09T12:00:00Z"), "segment-1", "new transcript")));

        new MeetingMinutesScheduler(jdbc, provider, true).runOnce();

        verify(jdbc).update(contains("status = CASE WHEN status = 'PAUSED' THEN status ELSE 'FAILED' END"),
                eq("HTTP_503"), eq("meeting-id"), eq(1L));
        verify(jdbc, never()).update(contains("last_segment_at = ?"), any(), any(), any(), any(), any(), any());
    }

    @Test
    void commitIsFencedByClaimGenerationSoLateResultsCannotOverwriteAfterPauseAndResume() {
        var jdbc = mock(JdbcTemplate.class);
        var provider = mock(DeepSeekMinutesClient.class);
        when(provider.isAvailable()).thenReturn(true);
        when(provider.summarize("new transcript", "existing minutes")).thenReturn("updated minutes");
        when(jdbc.queryForList(anyString(), eq(String.class))).thenReturn(List.of("123456789"));
        when(jdbc.queryForObject(anyString(), eq(String.class), eq("123456789"))).thenReturn("meeting-id");
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenReturn(List.of(new MeetingMinutesScheduler.MinutesInput("existing minutes", 4, null, null, 9)))
                .thenReturn(List.of(new MeetingMinutesScheduler.TranscriptInput(
                        Instant.parse("2026-12-09T12:00:00Z"), "segment-1", "new transcript")));
        when(jdbc.update(contains("UPDATE meeting_minutes SET processing = TRUE"), eq("meeting-id"))).thenReturn(1);
        when(jdbc.update(contains("SET content = ?"), any(), any(), any(), any(), any(), any(), anyLong(), anyLong()))
                .thenReturn(0);

        new MeetingMinutesScheduler(jdbc, provider, true).runOnce();

        verify(jdbc).update(contains("AND processing_generation = ?"), any(), any(), any(), any(),
                eq("meeting-id"), eq(4L), eq(9L));
        verify(jdbc).update(contains("AND processing_generation = ?"), eq("meeting-id"), eq(9L));
    }
}
