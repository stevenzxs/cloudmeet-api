package com.jitsimeet.api.transcript;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import org.mockito.ArgumentCaptor;

class TranscriptRetentionServiceTest {
    @Test
    void deletesSegmentsOnlyWhenTheirMeetingEndedAtLeastSevenDaysAgo() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(3);
        var service = new TranscriptRetentionService(jdbc);

        assertEquals(3, service.deleteExpiredSegments(Instant.parse("2026-12-09T12:00:00Z")));
        var sql = ArgumentCaptor.forClass(String.class);
        var args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(sql.capture(), args.capture());
        assertEquals(true, sql.getValue().contains("ended_at <= (?::TIMESTAMPTZ - INTERVAL '7 days')"));
        assertEquals(java.sql.Timestamp.from(Instant.parse("2026-12-09T12:00:00Z")), args.getValue()[0]);
    }
}
