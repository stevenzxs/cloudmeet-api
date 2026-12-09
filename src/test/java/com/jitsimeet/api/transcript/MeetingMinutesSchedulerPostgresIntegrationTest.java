package com.jitsimeet.api.transcript;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import com.jitsimeet.api.domain.Meeting;
import com.jitsimeet.api.dto.EndMeetingRequest;
import com.jitsimeet.api.mapper.MeetingBannerMapper;
import com.jitsimeet.api.mapper.MeetingMapper;
import com.jitsimeet.api.service.CreatorRecoveryService;
import com.jitsimeet.api.service.HostAuthorityFence;
import com.jitsimeet.api.service.JitsiTokenService;
import com.jitsimeet.api.service.MeetingService;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;

@Testcontainers(disabledWithoutDocker = true)
class MeetingMinutesSchedulerPostgresIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16.6-alpine");

    @Test
    void schedulerClaimsSummarizesAndAdvancesCursorInPostgres() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("TRUNCATE meeting CASCADE");
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO meeting(id, room_name, subject, scheduled_start_time, scheduled_end_time, status, join_url, created_at)
                VALUES (?, ?, ?, ?, ?, 'RUNNING', '', ?)
                """, "minutes-meeting", "123456789", "test", Timestamp.from(now.minusSeconds(60)),
                Timestamp.from(now.plusSeconds(3600)), Timestamp.from(now));
        jdbc.update("""
                INSERT INTO meeting_minutes(meeting_id, content, version, status, updated_at, disclosed_at)
                VALUES (?, 'existing summary', 0, 'IDLE', ?, ?)
                """, "minutes-meeting", Timestamp.from(now.minusSeconds(600)), Timestamp.from(now.minusSeconds(30)));
        jdbc.update("""
                INSERT INTO meeting_transcript_segment(meeting_id, meeting_instance_id, segment_id, occurred_at, room_name, text_body)
                VALUES (?, ?, ?, ?, ?, ?)
                """, "minutes-meeting", "instance-1", "segment-1", Timestamp.from(now.minusSeconds(10)), "123456789", "Discussed launch date");

        var provider = mock(DeepSeekMinutesClient.class);
        when(provider.isAvailable()).thenReturn(true);
        when(provider.summarize("Discussed launch date", "existing summary")).thenReturn("{\"summary\":\"Launch date discussed\",\"todos\":[]}");
        new MeetingMinutesScheduler(jdbc, provider, true).runOnce();

        var result = jdbc.queryForMap("""
                SELECT content, version, status, last_segment_at, last_segment_id, processing, processing_generation
                FROM meeting_minutes WHERE meeting_id = ?
                """, "minutes-meeting");
        assertEquals("{\"summary\":\"Launch date discussed\",\"todos\":[]}", result.get("content"));
        assertEquals(1L, ((Number) result.get("version")).longValue());
        assertEquals("IDLE", result.get("status"));
        assertEquals(now.minusSeconds(10).getEpochSecond(), ((Timestamp) result.get("last_segment_at")).toInstant().getEpochSecond());
        assertEquals("segment-1", result.get("last_segment_id"));
        assertEquals(false, result.get("processing"));
        assertEquals(1L, ((Number) result.get("processing_generation")).longValue());

        jdbc.update("""
                INSERT INTO meeting_transcript_segment(meeting_id, meeting_instance_id, segment_id, occurred_at, room_name, text_body)
                VALUES ('minutes-meeting', 'instance-1', 'segment-2', ?, '123456789', 'Within cadence window')
                """, Timestamp.from(now.minusSeconds(5)));
        new MeetingMinutesScheduler(jdbc, provider, true).runOnce();
        verify(provider).summarize("Discussed launch date", "existing summary");
        verify(provider, never()).summarize("Discussed launch date\nWithin cadence window", "{\"summary\":\"Launch date discussed\",\"todos\":[]}");
    }

    @Test
    void pauseAndResumeDuringProviderCallRejectsLateResult() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("TRUNCATE meeting CASCADE");
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO meeting(id, room_name, subject, scheduled_start_time, scheduled_end_time, status, join_url, created_at)
                VALUES (?, ?, ?, ?, ?, 'RUNNING', '', ?)
                """, "pause-meeting", "987654321", "test", Timestamp.from(now.minusSeconds(60)),
                Timestamp.from(now.plusSeconds(3600)), Timestamp.from(now));
        jdbc.update("""
                INSERT INTO meeting_minutes(meeting_id, content, version, status, updated_at, disclosed_at)
                VALUES (?, 'keep this', 3, 'IDLE', ?, ?)
                """, "pause-meeting", Timestamp.from(now.minusSeconds(600)), Timestamp.from(now.minusSeconds(30)));
        jdbc.update("""
                INSERT INTO meeting_transcript_segment(meeting_id, meeting_instance_id, segment_id, occurred_at, room_name, text_body)
                VALUES (?, ?, ?, ?, ?, ?)
                """, "pause-meeting", "instance-2", "segment-1", Timestamp.from(now.minusSeconds(10)), "987654321", "New text");

        var provider = mock(DeepSeekMinutesClient.class);
        when(provider.isAvailable()).thenReturn(true);
        doAnswer(call -> {
            jdbc.update("""
                    UPDATE meeting_minutes SET status = 'PAUSED', processing = FALSE, processing_at = NULL,
                      processing_generation = processing_generation + 1 WHERE meeting_id = ?
                    """, "pause-meeting");
            jdbc.update("UPDATE meeting_minutes SET status = 'IDLE' WHERE meeting_id = ?", "pause-meeting");
            return "stale generated minutes";
        }).when(provider).summarize("New text", "keep this");

        new MeetingMinutesScheduler(jdbc, provider, true).runOnce();

        var result = jdbc.queryForMap("SELECT content, version, last_segment_at, processing, status FROM meeting_minutes WHERE meeting_id = ?",
                "pause-meeting");
        assertEquals("keep this", result.get("content"));
        assertEquals(3L, ((Number) result.get("version")).longValue());
        org.junit.jupiter.api.Assertions.assertNull(result.get("last_segment_at"));
        assertEquals(false, result.get("processing"));
        assertEquals("IDLE", result.get("status"));
    }

    @Test
    void concurrentWorkersCreateOnlyOneClaimAndProviderCall() throws Exception {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        var setup = new JdbcTemplate(dataSource);
        setup.execute("TRUNCATE meeting CASCADE");
        Instant now = Instant.now();
        setup.update("""
                INSERT INTO meeting(id, room_name, subject, scheduled_start_time, scheduled_end_time, status, join_url, created_at)
                VALUES (?, ?, ?, ?, ?, 'RUNNING', '', ?)
                """, "concurrent-meeting", "192837465", "test", Timestamp.from(now.minusSeconds(60)),
                Timestamp.from(now.plusSeconds(3600)), Timestamp.from(now));
        setup.update("""
                INSERT INTO meeting_minutes(meeting_id, content, version, status, updated_at, disclosed_at)
                VALUES (?, 'existing', 1, 'IDLE', ?, ?)
                """, "concurrent-meeting", Timestamp.from(now.minusSeconds(600)), Timestamp.from(now.minusSeconds(30)));
        setup.update("""
                INSERT INTO meeting_transcript_segment(meeting_id, meeting_instance_id, segment_id, occurred_at, room_name, text_body)
                VALUES (?, ?, ?, ?, ?, ?)
                """, "concurrent-meeting", "instance-3", "segment-1", Timestamp.from(now.minusSeconds(10)), "192837465", "One update");

        var provider = mock(DeepSeekMinutesClient.class);
        when(provider.isAvailable()).thenReturn(true);
        var providerStarted = new CountDownLatch(1);
        var releaseProvider = new CountDownLatch(1);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        doAnswer(call -> {
            calls.incrementAndGet();
            providerStarted.countDown();
            if (!releaseProvider.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("test provider release timed out");
            return "new summary";
        }).when(provider).summarize("One update", "existing");

        var pool = Executors.newFixedThreadPool(2);
        try {
            var workerOne = pool.submit(() -> new MeetingMinutesScheduler(new JdbcTemplate(dataSource), provider, true).runOnce());
            org.junit.jupiter.api.Assertions.assertTrue(providerStarted.await(10, TimeUnit.SECONDS), "first worker should reach the provider");
            var workerTwo = pool.submit(() -> new MeetingMinutesScheduler(new JdbcTemplate(dataSource), provider, true).runOnce());
            workerTwo.get(10, TimeUnit.SECONDS);
            releaseProvider.countDown();
            workerOne.get(10, TimeUnit.SECONDS);
        } finally {
            releaseProvider.countDown();
            pool.shutdownNow();
        }

        var state = setup.queryForMap("SELECT content, version, processing_generation FROM meeting_minutes WHERE meeting_id = ?",
                "concurrent-meeting");
        assertEquals(1, calls.get());
        assertEquals("new summary", state.get("content"));
        assertEquals(2L, ((Number) state.get("version")).longValue());
        assertEquals(1L, ((Number) state.get("processing_generation")).longValue());
    }

    @Test
    void failedSummaryRemainsRetryableAndSuccessfulRetryAdvancesCursor() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("TRUNCATE meeting CASCADE");
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO meeting(id, room_name, subject, scheduled_start_time, scheduled_end_time, status, join_url, created_at)
                VALUES ('retry-meeting', '192837466', 'test', ?, ?, 'RUNNING', '', ?)
                """, Timestamp.from(now.minusSeconds(60)), Timestamp.from(now.plusSeconds(3600)), Timestamp.from(now));
        jdbc.update("""
                INSERT INTO meeting_minutes(meeting_id, content, version, status, updated_at, disclosed_at)
                VALUES ('retry-meeting', 'prior summary', 1, 'IDLE', ?, ?)
                """, Timestamp.from(now.minusSeconds(600)), Timestamp.from(now.minusSeconds(30)));
        insertSegment(jdbc, "retry-meeting", "192837466", "retry-segment", now.minusSeconds(10));

        var provider = mock(DeepSeekMinutesClient.class);
        when(provider.isAvailable()).thenReturn(true);
        when(provider.summarize("retention test text", "prior summary"))
                .thenThrow(new DeepSeekMinutesClient.ProviderException("HTTP_503"))
                .thenReturn("retried summary");

        var scheduler = new MeetingMinutesScheduler(jdbc, provider, true);
        scheduler.runOnce();
        var failed = jdbc.queryForMap("SELECT content, status, last_error_code, last_segment_id FROM meeting_minutes WHERE meeting_id='retry-meeting'");
        assertEquals("prior summary", failed.get("content"));
        assertEquals("FAILED", failed.get("status"));
        assertEquals("HTTP_503", failed.get("last_error_code"));
        org.junit.jupiter.api.Assertions.assertNull(failed.get("last_segment_id"));

        scheduler.runOnce();

        var retried = jdbc.queryForMap("SELECT content, status, last_error_code, last_segment_id, version FROM meeting_minutes WHERE meeting_id='retry-meeting'");
        assertEquals("retried summary", retried.get("content"));
        assertEquals("IDLE", retried.get("status"));
        org.junit.jupiter.api.Assertions.assertNull(retried.get("last_error_code"));
        assertEquals("retry-segment", retried.get("last_segment_id"));
        assertEquals(2L, ((Number) retried.get("version")).longValue());
    }

    @Test
    void retentionDeletesOnlySegmentsWhoseMeetingEndedAtLeastSevenDaysAgo() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("TRUNCATE meeting CASCADE");
        Instant now = Instant.parse("2026-12-09T12:00:00Z");
        insertMeeting(jdbc, "old-ended", "100000001", now.minusSeconds(9 * 86400), now.minusSeconds(8 * 86400));
        insertMeeting(jdbc, "recent-ended", "100000002", now.minusSeconds(2 * 86400), now.minusSeconds(86400));
        insertMeeting(jdbc, "still-running", "100000003", now.minusSeconds(9 * 86400), null);
        insertSegment(jdbc, "old-ended", "100000001", "old-segment", now.minusSeconds(9 * 86400));
        insertSegment(jdbc, "recent-ended", "100000002", "recent-segment", now.minusSeconds(2 * 86400));
        insertSegment(jdbc, "still-running", "100000003", "running-segment", now.minusSeconds(9 * 86400));

        int deleted = new TranscriptRetentionService(jdbc).deleteExpiredSegments(now);

        assertEquals(1, deleted);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM meeting_transcript_segment WHERE meeting_id = 'old-ended'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM meeting_transcript_segment WHERE meeting_id = 'recent-ended'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM meeting_transcript_segment WHERE meeting_id = 'still-running'", Integer.class));
    }

    @Test
    void endedMeetingKeepsHistoryForSevenDaysButRejectsJoinAndNewTranscript() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("TRUNCATE meeting CASCADE");
        Instant now = Instant.now();
        jdbc.update("""
                INSERT INTO meeting(id, room_name, subject, host_key, creator_id, scheduled_start_time, scheduled_end_time,
                                    started_at, status, join_url, created_at)
                VALUES ('ended-lifecycle', '111222333', 'ended test', 'host-secret', 'owner', ?, ?, ?, 'RUNNING', '', ?)
                """, Timestamp.from(now.minusSeconds(60)), Timestamp.from(now.plusSeconds(3600)),
                Timestamp.from(now.minusSeconds(60)), Timestamp.from(now.minusSeconds(60)));
        jdbc.update("""
                INSERT INTO meeting_minutes(meeting_id, content, version, status, updated_at, disclosed_at)
                VALUES ('ended-lifecycle', 'retained summary', 1, 'IDLE', ?, ?)
                """, Timestamp.from(now), Timestamp.from(now));
        insertSegment(jdbc, "ended-lifecycle", "111222333", "before-end", now.minusSeconds(5));

        MeetingMapper meetings = mock(MeetingMapper.class);
        var persisted = new Meeting("111222333", "ended test", "", "host", "host-secret", "owner",
                now.minusSeconds(60), now.plusSeconds(3600), Meeting.STATUS_RUNNING);
        org.springframework.test.util.ReflectionTestUtils.setField(persisted, "id", "ended-lifecycle");
        when(meetings.findByRoomName("111222333")).thenAnswer(call -> {
            var row = jdbc.queryForMap("SELECT status, ended_at FROM meeting WHERE id='ended-lifecycle'");
            if ("ENDED".equals(row.get("status"))) persisted.end();
            return java.util.Optional.of(persisted);
        });
        when(meetings.updateStatusAuthorized("111222333", "host-secret", Meeting.STATUS_RUNNING, Meeting.STATUS_ENDED))
                .thenAnswer(call -> {
                    int changed = jdbc.update("UPDATE meeting SET status='ENDED', ended_at=CURRENT_TIMESTAMP WHERE id='ended-lifecycle'");
                    persisted.end();
                    return changed;
                });
        var fence = mock(HostAuthorityFence.class);
        when(fence.isActive("111222333")).thenReturn(true);
        var manager = new MeetingService(meetings, mock(MeetingBannerMapper.class), mock(JitsiTokenService.class),
                mock(CreatorRecoveryService.class), fence);
        manager.end("111222333", new EndMeetingRequest("host-secret"));

        var minutes = new MeetingMinutesService(meetings, jdbc, fence).read("111222333", "host-secret");
        var transcript = new TranscriptReadService(meetings, jdbc, fence).read("111222333", "host-secret", null, 100);
        assertEquals("ENDED", jdbc.queryForObject("SELECT status FROM meeting WHERE id='ended-lifecycle'", String.class));
        assertEquals("retained summary", minutes.content());
        assertEquals(1, transcript.size());
        assertEquals("before-end", jdbc.queryForObject("SELECT segment_id FROM meeting_transcript_segment WHERE meeting_id='ended-lifecycle'", String.class));
        var joinError = org.junit.jupiter.api.Assertions.assertThrows(com.jitsimeet.api.exception.ApiException.class,
                () -> manager.joinCheck("111222333", new com.jitsimeet.api.dto.JoinMeetingRequest("")));
        assertEquals(com.jitsimeet.api.exception.ApiErrorCode.MEETING_CLOSED.getCode(), joinError.getCode());

        var ingestor = new TranscriptIngestService(meetings, jdbc, "ingest-secret");
        var request = new TranscriptIngestRequest("111222333", "instance-after-end", "late-segment", now,
                "must not persist", null);
        var ingestError = org.junit.jupiter.api.Assertions.assertThrows(TranscriptIngestException.class,
                () -> ingestor.ingest("ingest-secret", request));
        assertEquals(org.springframework.http.HttpStatus.CONFLICT, ingestError.status());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM meeting_transcript_segment WHERE meeting_id='ended-lifecycle'", Integer.class));
    }

    @Test
    void endedMeetingOutsideSevenDayWindowIsNotReadableButHistoryRowRemains() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("TRUNCATE meeting CASCADE");
        Instant now = Instant.now();
        Instant endedAt = now.minusSeconds(7 * 86400 + 60);
        insertMeeting(jdbc, "expired-history", "111222334", now.minusSeconds(8 * 86400), endedAt);
        jdbc.update("""
                INSERT INTO meeting_minutes(meeting_id, content, version, status, updated_at, disclosed_at)
                VALUES ('expired-history', 'old summary', 2, 'IDLE', ?, ?)
                """, Timestamp.from(endedAt), Timestamp.from(endedAt));
        insertSegment(jdbc, "expired-history", "111222334", "old-segment", endedAt);

        MeetingMapper meetings = mock(MeetingMapper.class);
        var meeting = new Meeting("111222334", "test", "", "host", "expired-host-key", "owner",
                now.minusSeconds(8 * 86400), now.minusSeconds(7 * 86400), Meeting.STATUS_ENDED);
        meeting.end();
        org.springframework.test.util.ReflectionTestUtils.setField(meeting, "endedAt", endedAt);
        org.springframework.test.util.ReflectionTestUtils.setField(meeting, "id", "expired-history");
        when(meetings.findByRoomName("111222334")).thenReturn(java.util.Optional.of(meeting));
        var fence = mock(HostAuthorityFence.class);
        when(fence.isActive("111222334")).thenReturn(true);

        org.junit.jupiter.api.Assertions.assertThrows(ResponseStatusException.class,
                () -> new TranscriptReadService(meetings, jdbc, fence).read("111222334", "expired-host-key", null, 100));
        org.junit.jupiter.api.Assertions.assertThrows(ResponseStatusException.class,
                () -> new MeetingMinutesService(meetings, jdbc, fence).read("111222334", "expired-host-key"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM meeting WHERE id='expired-history'", Integer.class));

        new TranscriptRetentionService(jdbc).deleteExpiredSegments(now);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM meeting_transcript_segment WHERE meeting_id='expired-history'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM meeting_minutes WHERE meeting_id='expired-history'", Integer.class));
    }

    private static void insertMeeting(JdbcTemplate jdbc, String id, String roomName, Instant startedAt, Instant endedAt) {
        jdbc.update("""
                INSERT INTO meeting(id, room_name, subject, scheduled_start_time, scheduled_end_time, started_at, ended_at,
                                    status, join_url, created_at)
                VALUES (?, ?, 'test', ?, ?, ?, ?, ?, '', ?)
                """, id, roomName, Timestamp.from(startedAt), Timestamp.from(startedAt.plusSeconds(3600)),
                Timestamp.from(startedAt), endedAt == null ? null : Timestamp.from(endedAt),
                endedAt == null ? "RUNNING" : "ENDED", Timestamp.from(startedAt));
    }

    private static void insertSegment(JdbcTemplate jdbc, String meetingId, String roomName, String segmentId, Instant at) {
        jdbc.update("""
                INSERT INTO meeting_transcript_segment(meeting_id, meeting_instance_id, segment_id, occurred_at, room_name, text_body)
                VALUES (?, 'instance-retention', ?, ?, ?, 'retention test text')
                """, meetingId, segmentId, Timestamp.from(at), roomName);
    }
}
