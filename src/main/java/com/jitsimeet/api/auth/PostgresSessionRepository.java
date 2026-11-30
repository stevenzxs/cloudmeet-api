package com.jitsimeet.api.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PostgresSessionRepository implements SessionRepository {
    private final JdbcTemplate jdbc;
    public PostgresSessionRepository(DataSource source) { jdbc = new JdbcTemplate(source); }

    @Override public void create(String sessionId, UUID userId, Instant expiresAt) {
        jdbc.update("INSERT INTO user_session(id,user_id,session_id_hash,expires_at) VALUES (?,?,?,?)",
            UUID.randomUUID(), userId, hash(sessionId), Timestamp.from(expiresAt));
    }
    @Override public Optional<Session> findActive(String sessionId, Instant now) {
        if (sessionId == null || sessionId.length() < 32 || sessionId.length() > 128) return Optional.empty();
        return jdbc.query("SELECT user_id,expires_at FROM user_session WHERE session_id_hash=? AND revoked_at IS NULL AND expires_at>?",
            rs -> rs.next() ? Optional.of(new Session(rs.getObject("user_id", UUID.class), rs.getTimestamp("expires_at").toInstant())) : Optional.empty(), hash(sessionId), Timestamp.from(now));
    }
    @Override public void revoke(String sessionId, Instant now) {
        if (sessionId != null) jdbc.update("UPDATE user_session SET revoked_at=? WHERE session_id_hash=? AND revoked_at IS NULL", Timestamp.from(now), hash(sessionId));
    }
    @Override public void revokeAllForUser(UUID userId) {
        jdbc.update("UPDATE user_session SET revoked_at=CURRENT_TIMESTAMP WHERE user_id=? AND revoked_at IS NULL", userId);
    }
    static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
