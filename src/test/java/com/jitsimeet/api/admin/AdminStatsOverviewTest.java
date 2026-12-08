package com.jitsimeet.api.admin;

import com.jitsimeet.api.admin.dto.AdminStatsOverviewResponse;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers(disabledWithoutDocker = true)
class AdminStatsOverviewTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16.6-alpine");

    private static JdbcTemplate migrated() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("TRUNCATE meeting, admin_audit, user_session, admin_bootstrap_metadata, user_account CASCADE");
        return jdbc;
    }

    private static void meeting(JdbcTemplate jdbc, String room, String status, String startedSql, String endedSql,
                                String schedStartSql, String schedEndSql) {
        jdbc.update("INSERT INTO meeting(id, room_name, subject, scheduled_start_time, scheduled_end_time, started_at, ended_at, status, join_url, created_at) "
                + "VALUES (?, ?, 's', " + schedStartSql + ", " + schedEndSql + ", " + startedSql + ", " + endedSql + ", ?, '', now())",
            UUID.randomUUID().toString(), room, status);
    }

    @Test
    void overviewAggregatesMeetingGroupsAndUserStatuses() {
        var jdbc = migrated();
        meeting(jdbc, "run-1", "RUNNING", "now() - interval '1 hour'", "NULL", "now() - interval '2 hours'", "now() + interval '1 hour'");
        meeting(jdbc, "run-2", "RUNNING", "NULL", "NULL", "now()", "now() + interval '1 hour'");
        meeting(jdbc, "sched-1", "SCHEDULED", "NULL", "NULL", "now() + interval '1 day'", "now() + interval '1 day 2 hours'");
        meeting(jdbc, "end-1", "ENDED", "TIMESTAMP '2026-01-01 10:00:00+00'", "TIMESTAMP '2026-01-01 11:30:00+00'", "TIMESTAMP '2026-01-01 10:00:00+00'", "TIMESTAMP '2026-01-01 11:30:00+00'");
        meeting(jdbc, "end-2", "ENDED", "TIMESTAMP '2026-01-02 10:00:00+00'", "NULL", "TIMESTAMP '2026-01-02 10:00:00+00'", "TIMESTAMP '2026-01-02 11:00:00+00'");
        meeting(jdbc, "cancel-1", "CANCELLED", "NULL", "NULL", "now()", "now() + interval '1 hour'");
        jdbc.update("INSERT INTO user_account(id,account,normalized_account,password_hash,english_name,chinese_name,status,role) VALUES (?,?,?,?,?,?,?,?)",
            UUID.randomUUID(), "a1", "a1", "$2a$12$t", "A", "甲", "APPROVED", "ADMIN");
        jdbc.update("INSERT INTO user_account(id,account,normalized_account,password_hash,english_name,chinese_name,status,role) VALUES (?,?,?,?,?,?,?,?)",
            UUID.randomUUID(), "a2", "a2", "$2a$12$t", "B", "乙", "PENDING", "USER");
        jdbc.update("INSERT INTO user_account(id,account,normalized_account,password_hash,english_name,chinese_name,status,role) VALUES (?,?,?,?,?,?,?,?)",
            UUID.randomUUID(), "a3", "a3", "$2a$12$t", "C", "丙", "DISABLED", "USER");

        var stats = new AdminStatsMapper(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())).overview();

        assertEquals(2, stats.running().count());
        assertTrue(stats.running().totalSeconds() >= 3600 && stats.running().totalSeconds() < 3660,
            "running total = now - started_at, null started_at counts as 0, got " + stats.running().totalSeconds());
        assertEquals(1, stats.scheduled().count());
        assertEquals(7200, stats.scheduled().totalSeconds());
        assertEquals(2, stats.ended().count());
        assertEquals(5400, stats.ended().totalSeconds(), "ended with null ended_at contributes 0 seconds");
        assertEquals(3, stats.users().total());
        assertEquals(1, stats.users().approved());
        assertEquals(1, stats.users().pending());
        assertEquals(1, stats.users().disabled());
        assertEquals(0, stats.users().rejected());
    }
}
