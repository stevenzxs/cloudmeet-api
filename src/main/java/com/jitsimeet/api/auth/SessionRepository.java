package com.jitsimeet.api.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface SessionRepository {
    record Session(UUID userId, Instant expiresAt) { }
    void create(String sessionId, UUID userId, Instant expiresAt);
    Optional<Session> findActive(String sessionId, Instant now);
    void revoke(String sessionId, Instant now);
    void revokeAllForUser(UUID userId);
}
