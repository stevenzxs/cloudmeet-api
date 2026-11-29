package com.jitsimeet.api.auth;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SessionRevocationTest {
    @Test
    void cookieSessionIdIsNeverStoredInPlaintextAndCanBeRevokedByUser() {
        var repository = new InMemorySessionRepository();
        var userId = UUID.randomUUID();
        var sessionId = SessionCookieService.newSessionId();
        repository.create(sessionId, userId, Instant.now().plusSeconds(60));

        assertTrue(repository.findActive(sessionId, Instant.now()).isPresent());
        assertFalse(repository.storedValues().contains(sessionId));
        repository.revokeAllForUser(userId);
        assertTrue(repository.findActive(sessionId, Instant.now()).isEmpty());
    }

    @Test
    void expiredSessionsAreNotActive() {
        var repository = new InMemorySessionRepository();
        var sessionId = SessionCookieService.newSessionId();
        repository.create(sessionId, UUID.randomUUID(), Instant.now().minusSeconds(1));
        assertTrue(repository.findActive(sessionId, Instant.now()).isEmpty());
    }
}
