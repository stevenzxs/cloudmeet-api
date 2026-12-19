package com.jitsimeet.api.transcript;

import com.jitsimeet.api.domain.Meeting;
import com.jitsimeet.api.mapper.MeetingMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.StandardEnvironment;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TranscriptIngestServiceTest {
    private final MeetingMapper meetings = mock(MeetingMapper.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TranscriptIngestService service = new TranscriptIngestService(meetings, jdbc, "service-secret");

    @Test
    void transcriptServiceTokenIsBoundAtTheConfiguredPropertyPath() throws Exception {
        var sources = new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"));
        var environment = new StandardEnvironment();
        sources.forEach(environment.getPropertySources()::addLast);
        var binder = new Binder(ConfigurationPropertySources.get(environment));
        assertEquals("${TRANSCRIPT_INGEST_SERVICE_TOKEN:}", binder.bind("app.transcript.service-token", String.class).get());
        assertTrue(binder.bind("app.monitoring.services[0].name", String.class).isBound());
        assertFalse(binder.bind("app.transcript.services[0].name", String.class).isBound());
    }

    @Test
    void minutesSummaryDefaultsToEnabledWithExplicitKillSwitch() throws Exception {
        var sources = new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"));
        var environment = new StandardEnvironment();
        sources.forEach(environment.getPropertySources()::addLast);
        environment.getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource(
                "test", java.util.Map.of("JIGASI_BAILIAN_API_KEY", "asr-key")));
        var placeholders = new org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver(
                environment.getPropertySources());
        var binder = new Binder(ConfigurationPropertySources.get(environment), placeholders);

        assertEquals(Boolean.TRUE, binder.bind("app.ai-settings.minutes-enabled", Boolean.class).get());
        assertEquals(Boolean.TRUE, binder.bind("app.transcript.minutes.bailian-enabled", Boolean.class).get());
        assertEquals(Boolean.TRUE, binder.bind("app.transcript.minutes.scheduler-enabled", Boolean.class).get());
        assertEquals(Boolean.TRUE, binder.bind("app.transcript.minutes.finalizer-enabled", Boolean.class).get());
        assertEquals("", binder.bind("app.transcript.minutes.bailian-api-key", String.class).get());
        assertEquals(60_000L, binder.bind("app.transcript.minutes.interval-ms", Long.class).get());

        environment.getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource(
                "kill-switch", java.util.Map.of(
                        "MEETING_MINUTES_BAILIAN_ENABLED", "false",
                        "MEETING_MINUTES_SCHEDULER_ENABLED", "false",
                        "MEETING_MINUTES_FINALIZER_ENABLED", "false")));
        var disabledBinder = new Binder(ConfigurationPropertySources.get(environment),
                new org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver(
                        environment.getPropertySources()));
        assertEquals(Boolean.FALSE, disabledBinder.bind("app.transcript.minutes.bailian-enabled", Boolean.class).get());
        assertEquals(Boolean.FALSE, disabledBinder.bind("app.transcript.minutes.scheduler-enabled", Boolean.class).get());
        assertEquals(Boolean.FALSE, disabledBinder.bind("app.transcript.minutes.finalizer-enabled", Boolean.class).get());

        environment.getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource(
                "override", java.util.Map.of("BAILIAN_API_KEY", "summary-key")));
        var overrideBinder = new Binder(ConfigurationPropertySources.get(environment),
                new org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver(
                        environment.getPropertySources()));
        assertEquals("summary-key", overrideBinder.bind("app.transcript.minutes.bailian-api-key", String.class).get());
    }

    @Test
    void rejectsMissingOrIncorrectServiceTokenWithoutLookingUpMeeting() {
        assertThrows(TranscriptIngestException.class, () -> service.ingest(null, request()));
        assertThrows(TranscriptIngestException.class, () -> service.ingest("wrong", request()));
        verifyNoInteractions(meetings, jdbc);
    }

    @Test
    void rejectsUnknownClosedOrExpiredMeeting() {
        when(meetings.findByRoomName("123456789")).thenReturn(Optional.empty());
        assertThrows(TranscriptIngestException.class, () -> service.ingest("service-secret", request()));

        when(meetings.findByRoomName("123456789")).thenReturn(Optional.of(meeting(Meeting.STATUS_ENDED)));
        assertThrows(TranscriptIngestException.class, () -> service.ingest("service-secret", request()));
        verifyNoInteractions(jdbc);
    }

    @Test
    void insertsFinalTranscriptIdempotentlyWithoutReturningText() {
        when(meetings.findByRoomName("123456789")).thenReturn(Optional.of(meeting(Meeting.STATUS_RUNNING)));
        when(jdbc.update(anyString(), any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(1);

        var result = service.ingest("service-secret", request());

        assertTrue(result.accepted());
        verify(jdbc).update(contains("ON CONFLICT"), anyString(), eq("room-session-id"),
                eq("upstream-message-id"), eq(java.sql.Timestamp.from(Instant.parse("2026-12-09T10:00:00Z"))),
                eq("123456789"), eq("hello"), eq("speaker-1"), eq("Administrator"), any(java.sql.Timestamp.class));
    }

    @Test
    void rejectsOversizedTranscriptBeforePersistence() {
        var oversized = new TranscriptIngestRequest("123456789", "room-session-id", "segment-id",
                Instant.parse("2026-12-09T10:00:00Z"), "x".repeat(20_001), null);
        assertThrows(TranscriptIngestException.class, () -> service.ingest("service-secret", oversized));
        verifyNoInteractions(meetings, jdbc);
    }

    private TranscriptIngestRequest request() {
        return new TranscriptIngestRequest("123456789", "room-session-id", "upstream-message-id",
                Instant.parse("2026-12-09T10:00:00Z"), "hello", "speaker-1", "Administrator");
    }

    private Meeting meeting(String status) {
        Instant now = Instant.now();
        return new Meeting("123456789", "subject", null, null, "host", null,
                now.minusSeconds(3600), now.plusSeconds(3600), status);
    }
}
