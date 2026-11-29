package com.jitsimeet.api.auth;

import com.jitsimeet.api.auth.dto.UserProfileResponse;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {
    public record LoginResult(UserProfileResponse profile, String sessionId) { }
    private final UserService users;
    private final SessionRepository sessions;
    private final LoginRateLimiter limiter;
    private final long sessionSeconds;
    @org.springframework.beans.factory.annotation.Autowired
    public AuthService(UserService users, SessionRepository sessions, LoginRateLimiter limiter,
                       @Value("${app.auth.session-seconds:43200}") long sessionSeconds) { this(users,sessions,limiter,sessionSeconds,true); }
    AuthService(UserService users, SessionRepository sessions, LoginRateLimiter limiter, long sessionSeconds, boolean ignored) { this.users=users; this.sessions=sessions; this.limiter=limiter; this.sessionSeconds=sessionSeconds; }
    public LoginResult login(String account, String password) {
        return login(account, password, null);
    }
    public LoginResult login(String account, String password, String existingSessionId) {
        limiter.check(account);
        var user = account == null ? Optional.<UserAccount>empty() : users.findByNormalizedAccount(account);
        if (user.isEmpty() || user.get().getStatus()!=UserStatus.APPROVED || !users.matchesPassword(password,user.get().getPasswordHash())) {
            limiter.recordFailure(account); throw new AuthenticationFailedException();
        }
        limiter.recordSuccess(account);
        if (existingSessionId != null) {
            sessions.findActive(existingSessionId, Instant.now())
                .filter(existing -> existing.userId().equals(user.get().getId()))
                .ifPresent(existing -> sessions.revoke(existingSessionId, Instant.now()));
        }
        var id=SessionCookieService.newSessionId();
        sessions.create(id,user.get().getId(),Instant.now().plusSeconds(sessionSeconds));
        return new LoginResult(users.profile(user.get()),id);
    }
    public Optional<UserProfileResponse> current(String id) {
        var active=sessions.findActive(id,Instant.now());
        if (active.isEmpty()) return Optional.empty();
        var user=users.findById(active.get().userId());
        if (user.isEmpty() || user.get().getStatus()!=UserStatus.APPROVED) { sessions.revoke(id,Instant.now()); return Optional.empty(); }
        return Optional.of(users.profile(user.get()));
    }
    public void logout(String id) { sessions.revoke(id,Instant.now()); }
    public void revokeAllForUser(UUID id) { sessions.revokeAllForUser(id); }
    public static class AuthenticationFailedException extends RuntimeException { }
}
