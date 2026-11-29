package com.jitsimeet.api.config;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers(disabledWithoutDocker = true)
class PostgresSchemaIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16.6-alpine");

    @Test
    void freshMigrationCreatesLegacyAndIdentityTablesAndPreservesMapperDataTypes() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        var jdbc = new JdbcTemplate(dataSource);

        Set<String> tables = jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'", String.class)
            .stream().collect(Collectors.toSet());
        assertTrue(tables.containsAll(Set.of("meeting", "meeting_creator_recovery", "host_transfer_operation",
            "meeting_host_authority", "creator_host_reclaim", "host_transfer_recovery_audit", "meeting_banner",
            "user_account", "user_session", "admin_audit")), "all baseline tables must be migrated");

        Set<String> meetingColumns = jdbc.queryForList(
            "SELECT column_name FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'meeting'",
            String.class).stream().collect(Collectors.toSet());
        assertTrue(meetingColumns.containsAll(Set.of("creator_id", "ownership_source")),
            "legacy creator identity and explicit migration ownership provenance must coexist");

        jdbc.update("INSERT INTO meeting(id, room_name, subject, scheduled_start_time, scheduled_end_time, status, join_url, created_at, creator_id, ownership_source) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            "legacy-owner", "legacy-room", "legacy subject", Timestamp.from(Instant.parse("2026-11-29T12:34:56Z")),
            Timestamp.from(Instant.parse("2026-11-29T13:34:56Z")), "ENDED", "", Timestamp.from(Instant.parse("2026-11-29T12:34:56Z")),
            "admin-id", "LEGACY_MIGRATION");
        var provenance = jdbc.queryForMap("SELECT creator_id, ownership_source FROM meeting WHERE id = 'legacy-owner'");
        assertEquals("admin-id", provenance.get("creator_id"));
        assertEquals("LEGACY_MIGRATION", provenance.get("ownership_source"));

        Set<String> indexes = jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'", String.class)
            .stream().collect(Collectors.toSet());
        assertTrue(indexes.contains("uk_meeting_room_name"));
        assertTrue(indexes.contains("idx_meeting_visible_time"));
        Set<String> flywayVersions = jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success = TRUE", String.class)
            .stream().collect(Collectors.toSet());
        assertEquals(Set.of("1", "2", "3"), flywayVersions, "migration versions must be unique and include the admin metadata migration");
        assertTrue(jdbc.queryForObject("SELECT count(*) FROM information_schema.check_constraints WHERE constraint_name = 'meeting_host_authority_state_check'", Integer.class) > 0);

        Instant instant = Instant.parse("2026-11-29T12:34:56.123456Z");
        jdbc.update("INSERT INTO meeting(id, room_name, subject, scheduled_start_time, scheduled_end_time, status, join_url, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            "id", "room", "subject", Timestamp.from(instant), Timestamp.from(instant), "SCHEDULED", "", Timestamp.from(instant));
        assertEquals(instant, jdbc.queryForObject("SELECT scheduled_start_time FROM meeting WHERE id = 'id'", Timestamp.class).toInstant());

        jdbc.update("INSERT INTO meeting_banner(room_name, visible, updated_at) VALUES (?, ?, ?)", "room", true, 1732874096123L);
        var banner = jdbc.queryForMap("SELECT visible, updated_at FROM meeting_banner WHERE room_name = 'room'");
        assertEquals(true, banner.get("visible"));
        assertEquals(1732874096123L, ((Number) banner.get("updated_at")).longValue());
    }
}
