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
