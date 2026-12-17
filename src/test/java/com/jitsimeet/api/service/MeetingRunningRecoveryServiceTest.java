package com.jitsimeet.api.service;

import com.jitsimeet.api.mapper.MeetingMapper;
import com.jitsimeet.api.transcript.MeetingMinutesFinalizer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.ArgumentCaptor;

@Testcontainers(disabledWithoutDocker = true)
@ExtendWith(MockitoExtension.class)
class MeetingRunningRecoveryServiceTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16.6-alpine");

    private DriverManagerDataSource dataSource;
    private MeetingMapper mapper;

    @BeforeEach
    void setUp() {
        dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        org.apache.ibatis.session.Configuration configuration = new org.apache.ibatis.session.Configuration();
        configuration.setEnvironment(new org.apache.ibatis.mapping.Environment("test",
                new org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory(), dataSource));
        configuration.addMapper(MeetingMapper.class);
        org.apache.ibatis.session.SqlSessionFactory factory = new org.apache.ibatis.session.SqlSessionFactoryBuilder()
                .build(configuration);
        mapper = factory.openSession(true).getMapper(MeetingMapper.class);
        new org.springframework.jdbc.core.JdbcTemplate(dataSource).execute("TRUNCATE meeting CASCADE");
    }

    @Test
    void recoversOnlyRunningMeetingsAtOrBeforeCutoffAndIsIdempotent() {
        var jdbc = new org.springframework.jdbc.core.JdbcTemplate(dataSource);
        Instant now = Instant.now();
        Instant cutoff = now.minusSeconds(24 * 60 * 60L);
        insert(jdbc, "at-cutoff", "RUNNING", cutoff, null);
        insert(jdbc, "before-cutoff", "RUNNING", cutoff.minusMillis(1), null);
        insert(jdbc, "after-cutoff", "RUNNING", cutoff.plusMillis(1), null);
        insert(jdbc, "null-start", "RUNNING", null, null);
        insert(jdbc, "already-ended", "ENDED", cutoff.minusSeconds(10), null);
        insert(jdbc, "already-has-ended-at", "RUNNING", cutoff.minusSeconds(10), now.minusSeconds(1));

        var recovered = mapper.recoverTimedOut(cutoff, 100);

        assertEquals(2, recovered.size());
        assertEquals(java.util.Set.of("at-cutoff", "before-cutoff"), recovered.stream()
                .map(MeetingMapper.RecoveredMeeting::id).collect(java.util.stream.Collectors.toSet()));
        assertEquals(0, mapper.recoverTimedOut(cutoff, 100).size());
        assertEquals("ENDED", jdbc.queryForObject("SELECT status FROM meeting WHERE id='at-cutoff'", String.class));
        assertEquals("RUNNING", jdbc.queryForObject("SELECT status FROM meeting WHERE id='after-cutoff'", String.class));
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM meeting WHERE status='ENDED' AND ended_at IS NOT NULL", Integer.class));
    }

    @Test
    void finalizesOnlyClaimedMeetingsAndContinuesWhenOneFinalizationFails() {
        var jdbc = new org.springframework.jdbc.core.JdbcTemplate(dataSource);
        Instant now = Instant.now();
        Instant cutoff = now.minusSeconds(24 * 60 * 60L);
        insert(jdbc, "expired-one", "RUNNING", cutoff.minusSeconds(2), null);
        insert(jdbc, "expired-two", "RUNNING", cutoff.minusSeconds(1), null);
        insert(jdbc, "still-running", "RUNNING", cutoff.plusSeconds(3600), null);
        MeetingMinutesFinalizer finalizer = mock(MeetingMinutesFinalizer.class);
        doThrow(new IllegalStateException("test provider error")).when(finalizer).finalizeMeeting("expired-one");
        var claimService = new MeetingRunningRecoveryClaimService(mapper);
        var recovery = new MeetingRunningRecoveryService(claimService, finalizer, 86_400_000L);

        recovery.recoverTimedOutMeetings();

        verify(finalizer).finalizeMeeting("expired-one");
        verify(finalizer).finalizeMeeting("expired-two");
        verify(finalizer, never()).finalizeMeeting("still-running");
        assertEquals("ENDED", jdbc.queryForObject("SELECT status FROM meeting WHERE id='expired-one'", String.class));
        assertEquals("ENDED", jdbc.queryForObject("SELECT status FROM meeting WHERE id='expired-two'", String.class));
        assertEquals("RUNNING", jdbc.queryForObject("SELECT status FROM meeting WHERE id='still-running'", String.class));
        recovery.recoverTimedOutMeetings();
        verify(finalizer, org.mockito.Mockito.times(1)).finalizeMeeting("expired-one");
        verify(finalizer, org.mockito.Mockito.times(1)).finalizeMeeting("expired-two");
    }

    @Test
    void configuredTimeoutCannotExceedTwentyFourHours() {
        var claimService = mock(MeetingRunningRecoveryClaimService.class);
        var finalizer = mock(MeetingMinutesFinalizer.class);
        var recovery = new MeetingRunningRecoveryService(claimService, finalizer, 48 * 60 * 60_000L);
        Instant before = Instant.now();

        recovery.recoverTimedOutMeetings();

        ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
        org.mockito.Mockito.verify(claimService).claimTimedOut(cutoff.capture(), org.mockito.Mockito.eq(100));
        Instant expected = before.minusSeconds(24 * 60 * 60L);
        org.junit.jupiter.api.Assertions.assertTrue(Math.abs(cutoff.getValue().toEpochMilli() - expected.toEpochMilli()) < 1000);
    }

    @Test
    void rejectsNonPositiveTimeout() {
        var claimService = mock(MeetingRunningRecoveryClaimService.class);
        var finalizer = mock(MeetingMinutesFinalizer.class);

        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new MeetingRunningRecoveryService(claimService, finalizer, 0));
    }

    private void insert(org.springframework.jdbc.core.JdbcTemplate jdbc, String id, String status,
                        Instant startedAt, Instant endedAt) {
        Instant scheduled = Instant.now();
        jdbc.update("""
                INSERT INTO meeting(id, room_name, subject, scheduled_start_time, scheduled_end_time,
                    started_at, ended_at, status, join_url, created_at)
                VALUES (?, ?, 'test', ?, ?, ?, ?, ?, '', ?)
                """, id, UUID.randomUUID().toString(), Timestamp.from(scheduled), Timestamp.from(scheduled.plusSeconds(3600)),
                startedAt == null ? null : Timestamp.from(startedAt), endedAt == null ? null : Timestamp.from(endedAt),
                status, Timestamp.from(scheduled));
    }
}
