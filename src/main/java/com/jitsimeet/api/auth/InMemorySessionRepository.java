package com.jitsimeet.api.auth;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Test fixture only; production wiring always uses PostgresSessionRepository. */
public class InMemorySessionRepository implements SessionRepository {
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Map<String, UUID> owners = new ConcurrentHashMap<>();
    @Override public void create(String id, UUID user, Instant expiry) { var hash = PostgresSessionRepository.hash(id); sessions.put(hash, new Session(user, expiry)); owners.put(hash, user); }
    @Override public Optional<Session> findActive(String id, Instant now) { if (id == null) return Optional.empty(); var found = sessions.get(PostgresSessionRepository.hash(id)); return found != null && found.expiresAt().isAfter(now) ? Optional.of(found) : Optional.empty(); }
    @Override public void revoke(String id, Instant now) { if (id != null) sessions.remove(PostgresSessionRepository.hash(id)); }
    @Override public void revokeAllForUser(UUID user) { sessions.entrySet().removeIf(e -> user.equals(owners.get(e.getKey()))); }
    public java.util.Collection<String> storedValues() { return sessions.keySet(); }
}
