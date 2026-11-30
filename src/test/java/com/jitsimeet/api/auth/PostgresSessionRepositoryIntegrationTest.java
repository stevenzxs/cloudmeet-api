package com.jitsimeet.api.auth;

import com.jitsimeet.api.config.PostgresIntegrationTestSupport;
import com.jitsimeet.api.JitsiMeetApiApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@org.springframework.test.context.ContextConfiguration(classes = JitsiMeetApiApplication.class)
class PostgresSessionRepositoryIntegrationTest extends PostgresIntegrationTestSupport {
    @Autowired JdbcTemplate jdbc;

    @Test
    void sessionExpiryIsPersistedComparedAndRevokedAtExactInstants() {
        jdbc.update("TRUNCATE admin_audit, user_session, admin_bootstrap_metadata, user_account CASCADE");
        var userId = UUID.randomUUID();
        jdbc.update("INSERT INTO user_account(id,account,normalized_account,password_hash,english_name,chinese_name) VALUES (?,?,?,?,?,?)",
            userId, "session-user", "session-user", "test-hash", "Session", "会话");
        var repository = new PostgresSessionRepository(dataSource());
        var sessionId = "S".repeat(64);
        var expiry = Instant.parse("2026-11-30T10:11:12.123456Z");

        repository.create(sessionId, userId, expiry);

        assertEquals(expiry, repository.findActive(sessionId, expiry.minusNanos(1_000)).orElseThrow().expiresAt());
        assertTrue(repository.findActive(sessionId, expiry).isEmpty());
        var revokedAt = Instant.parse("2026-11-30T10:00:00.654321Z");
        repository.revoke(sessionId, revokedAt);
        assertTrue(repository.findActive(sessionId, expiry.minusSeconds(1)).isEmpty());
        assertEquals(revokedAt, jdbc.queryForObject("SELECT revoked_at FROM user_session WHERE user_id=?", java.sql.Timestamp.class, userId).toInstant());
    }

    private static DriverManagerDataSource dataSource() {
        return new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
