package com.jitsimeet.api.auth;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthControllerTest {
    @Test
    void approvedUserGetsOpaqueRotatingSessionAndProfileOnly() {
        var users = mock(UserService.class);
        var sessions = mock(SessionRepository.class);
        var limiter = new LoginRateLimiter(100, 60, true);
        var service = new AuthService(users, sessions, limiter, 3600, true);
        var user = user(UserStatus.APPROVED);
        when(users.findByNormalizedAccount("alice")).thenReturn(Optional.of(user));
        when(users.matchesPassword("secret", "hash")).thenReturn(true);
        when(users.profile(user)).thenReturn(new com.jitsimeet.api.auth.dto.UserProfileResponse(user.getId(), "alice", "Alice", "爱丽丝", UserStatus.APPROVED, UserRole.USER, Instant.now()));

        var first = service.login("alice", "secret");
        var second = service.login("alice", "secret");

        assertNotEquals(first.sessionId(), second.sessionId());
        assertEquals(UserStatus.APPROVED, first.profile().status());
        assertFalse(first.toString().contains("hash"));
        verify(sessions, times(2)).create(anyString(), eq(user.getId()), any(Instant.class));
    }

    @Test
    void allNonApprovedStatesAndBadPasswordsFailWithoutCreatingSession() {
        for (var status : new UserStatus[]{UserStatus.PENDING, UserStatus.REJECTED, UserStatus.DISABLED}) {
            var users = mock(UserService.class);
            var sessions = mock(SessionRepository.class);
            var service = new AuthService(users, sessions, new LoginRateLimiter(100, 60, true), 3600, true);
            when(users.findByNormalizedAccount("alice")).thenReturn(Optional.of(user(status)));
            assertThrows(AuthService.AuthenticationFailedException.class, () -> service.login("alice", "secret"));
            verify(sessions, never()).create(anyString(), any(), any());
        }
    }

    @Test
    void repeatedFailuresAreRateLimited() {
        var limiter = new LoginRateLimiter(2, 60, true);
        limiter.check("alice"); limiter.recordFailure("alice");
        limiter.check("alice"); limiter.recordFailure("alice");
        assertThrows(LoginRateLimiter.RateLimitedException.class, () -> limiter.check("alice"));
    }

    private static UserAccount user(UserStatus status) {
        var user = new UserAccount(); user.setId(UUID.randomUUID()); user.setAccount("alice");
        user.setNormalizedAccount("alice"); user.setPasswordHash("hash"); user.setEnglishName("Alice");
        user.setChineseName("爱丽丝"); user.setStatus(status); user.setRole(UserRole.USER); return user;
    }
}
