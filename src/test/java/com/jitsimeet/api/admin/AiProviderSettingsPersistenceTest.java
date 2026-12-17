package com.jitsimeet.api.admin;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers(disabledWithoutDocker = true)
class AiProviderSettingsPersistenceTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16.6-alpine");

    @Test void overrideUpsertAndClearPersistByProvider() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).load().migrate();
        var jdbc = new JdbcTemplate(source);
        jdbc.update("DELETE FROM meeting WHERE status = 'RUNNING'");
        jdbc.update("DELETE FROM meeting WHERE room_name IN ('race-guard-test', 'running-guard-test')");
        jdbc.execute("ALTER TABLE admin_ai_provider_setting DROP CONSTRAINT IF EXISTS reject_minutes_test");
        var repository = new AiProviderSettingsRepository(jdbc, new AdminAuditMapper(source));
        repository.upsert("asr", "apiKey", "only-asr-key", null);
        repository.upsert("minutes", "apiKey", "only-minutes-key", null);
        repository.upsert("service-plan", "plan", "MEETING_MANAGEMENT", null);
        repository.upsert("service-plan", "asrWebSocketUrl", "wss://asr.example.test/v1/asr/stream/direct", null);
        assertEquals("only-asr-key", repository.findProvider("asr").get("apiKey"));
        assertEquals("only-minutes-key", repository.findProvider("minutes").get("apiKey"));
        assertEquals("MEETING_MANAGEMENT", repository.findProvider("service-plan").get("plan"));
        assertEquals("wss://asr.example.test/v1/asr/stream/direct", repository.findProvider("service-plan").get("asrWebSocketUrl"));
        repository.clear("asr", null);
        assertTrue(repository.findProvider("asr").isEmpty());
        assertEquals("only-minutes-key", repository.findProvider("minutes").get("apiKey"));
    }

    @Test void databaseGuardRejectsEveryAiProviderWriteAndDeleteDuringRunningMeeting() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).load().migrate();
        var jdbc = new JdbcTemplate(source);
        jdbc.update("INSERT INTO meeting(id, room_name, subject, scheduled_start_time, scheduled_end_time, status, created_at) VALUES (?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'RUNNING', CURRENT_TIMESTAMP)", java.util.UUID.randomUUID().toString(), "running-guard-test", "guard test");
        var repository = new AiProviderSettingsRepository(jdbc, new AdminAuditMapper(source));
        for (String provider : java.util.List.of("asr", "minutes", "service-plan")) {
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> repository.upsert(provider, "test-key", "value", null));
        }
        repository.clear("asr", null);
        assertTrue(repository.findProvider("asr").isEmpty());
    }

    @Test void databaseGuardAllowsSettingsWritesAfterMeetingIsRecovered() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).load().migrate();
        var jdbc = new JdbcTemplate(source);
        jdbc.update("DELETE FROM meeting WHERE room_name IN ('recovery-guard-test')");
        jdbc.update("""
                INSERT INTO meeting(id, room_name, subject, scheduled_start_time, scheduled_end_time,
                    started_at, status, created_at)
                VALUES (?, 'recovery-guard-test', 'guard test', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP - INTERVAL '25 hours', 'RUNNING', CURRENT_TIMESTAMP)
                """, java.util.UUID.randomUUID().toString());
        var configuration = new org.apache.ibatis.session.Configuration();
        configuration.setEnvironment(new org.apache.ibatis.mapping.Environment("test",
                new org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory(), source));
        configuration.addMapper(com.jitsimeet.api.mapper.MeetingMapper.class);
        var mapper = new org.apache.ibatis.session.SqlSessionFactoryBuilder().build(configuration)
                .openSession(true).getMapper(com.jitsimeet.api.mapper.MeetingMapper.class);
        assertEquals(1, mapper.recoverTimedOut(java.time.Instant.now().minusSeconds(24 * 60 * 60L), 100).size());

        var repository = new AiProviderSettingsRepository(jdbc, new AdminAuditMapper(source));
        repository.upsert("service-plan", "plan", "MEETING_MANAGEMENT", null);

        assertEquals("MEETING_MANAGEMENT", repository.findProvider("service-plan").get("plan"));
    }

    @Test void unifiedSaveRollsBackAllNamespacesWhenPersistenceFails() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).load().migrate();
        var jdbc = new JdbcTemplate(source);
        jdbc.update("DELETE FROM meeting WHERE status = 'RUNNING'");
        jdbc.update("DELETE FROM meeting WHERE status = 'RUNNING'");
        var repository = new AiProviderSettingsRepository(jdbc, new AdminAuditMapper(source));
        jdbc.execute("ALTER TABLE admin_ai_provider_setting ADD CONSTRAINT reject_minutes_test CHECK (provider <> 'minutes')");
        var service = new AiProviderSettingsService(repository, new AiProviderSettingsProperties());
        assertThrows(RuntimeException.class, () -> new TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(source))
                .execute(status -> {
                    service.saveUnifiedSettings(new com.jitsimeet.api.admin.dto.UnifiedAiSettingsUpdate(
                            "BAILIAN", "asr-secret", "ws-1", "asr-model", "minutes-secret",
                            "https://example.test/chat", "qwen-model", null, null, null));
                    return null;
                }));
        assertTrue(repository.findProvider("asr").isEmpty());
        assertTrue(repository.findProvider("minutes").isEmpty());
        assertTrue(repository.findProvider("service-plan").isEmpty());
        jdbc.execute("ALTER TABLE admin_ai_provider_setting DROP CONSTRAINT reject_minutes_test");
    }

    @Test void databaseLockClosesRaceWithMeetingStartingDuringSettingsWrite() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).load().migrate();
        var jdbc = new JdbcTemplate(source);
        jdbc.update("DELETE FROM meeting WHERE status = 'RUNNING'");
        jdbc.update("INSERT INTO meeting(id, room_name, subject, scheduled_start_time, scheduled_end_time, status, created_at) VALUES (?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'RUNNING', CURRENT_TIMESTAMP)", java.util.UUID.randomUUID().toString(), "race-guard-test", "guard test");
        var repository = new AiProviderSettingsRepository(jdbc, new AdminAuditMapper(source));
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> new TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(source))
                .execute(status -> {
                    repository.lockMeetingTableForSettingsChange();
                    if (repository.hasRunningMeeting()) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT);
                    repository.upsert("asr", "apiKey", "must-not-write", null);
                    return null;
                }));
        assertTrue(repository.findProvider("asr").isEmpty());
    }
}
