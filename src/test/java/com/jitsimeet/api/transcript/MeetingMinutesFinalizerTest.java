package com.jitsimeet.api.transcript;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class MeetingMinutesFinalizerTest {
    @Test
    void backfillDoesNothingWhenDisabledOrProviderUnavailable() {
        var jdbc = mock(JdbcTemplate.class);
        var provider = mock(MinutesProvider.class);

        new MeetingMinutesFinalizer(jdbc, provider, false).backfillMissingFinalMinutes();
        when(provider.isAvailable()).thenReturn(false);
        new MeetingMinutesFinalizer(jdbc, provider, true).backfillMissingFinalMinutes();

        verifyNoInteractions(jdbc);
        verify(provider, never()).generateFinal(anyString(), anyString());
    }

    @Test
    void preservesBailianProviderErrorCodeOnFailure() {
        var jdbc = mock(JdbcTemplate.class);
        var provider = mock(MinutesProvider.class);
        when(provider.isAvailable()).thenReturn(true);
        when(jdbc.queryForList(contains("UPDATE meeting_minutes SET status = 'FINALIZING'"), eq(String.class), eq("meeting-a")))
                .thenReturn(List.of("1"));
        when(jdbc.queryForList(contains("SELECT text_body FROM meeting_transcript_segment"), eq(String.class), eq("meeting-a")))
                .thenReturn(List.of("hello"));
        when(jdbc.queryForObject(contains("SELECT room_name FROM meeting"), eq(String.class), eq("meeting-a")))
                .thenReturn("402434255");
        when(provider.generateFinal("hello", "402434255"))
                .thenThrow(new BailianMinutesClient.ProviderException("HTTP_TIMEOUT"));

        new MeetingMinutesFinalizer(jdbc, provider, true).finalizeMeeting("meeting-a");

        verify(jdbc).update(contains("last_error_code=?"), eq("HTTP_TIMEOUT"), eq("meeting-a"), eq(1L));
    }

    @Test
    void finalizeClaimAllowsRetryingPreviouslyFailedMeetings() {
        var jdbc = mock(JdbcTemplate.class);
        var provider = mock(MinutesProvider.class);
        when(provider.isAvailable()).thenReturn(true);
        when(jdbc.queryForList(contains("UPDATE meeting_minutes SET status = 'FINALIZING'"), eq(String.class), eq("meeting-failed")))
                .thenReturn(List.of());

        new MeetingMinutesFinalizer(jdbc, provider, true).finalizeMeeting("meeting-failed");

        verify(jdbc).queryForList(contains("status IN ('IDLE', 'FAILED')"), eq(String.class), eq("meeting-failed"));
    }

    @Test
    void backfillFinalizesEachEndedMeetingMissingFormalMinutes() {
        var jdbc = mock(JdbcTemplate.class);
        var provider = mock(MinutesProvider.class);
        when(provider.isAvailable()).thenReturn(true);
        var finalizer = new MeetingMinutesFinalizer(jdbc, provider, true);
        var spy = spy(finalizer);
        doNothing().when(spy).finalizeMeeting(anyString());
        when(jdbc.queryForList(contains("m.status = 'ENDED'"), eq(String.class)))
                .thenReturn(List.of("meeting-a", "meeting-b"));

        spy.backfillMissingFinalMinutes();

        verify(spy).finalizeMeeting("meeting-a");
        verify(spy).finalizeMeeting("meeting-b");
    }
}
