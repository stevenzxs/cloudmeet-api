package com.jitsimeet.api.auth;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.support.PropertySourcesPlaceholderConfigurer;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthControllerTest {
    @Test
    void mobileLoginReturnsBearerCredentialWithoutSettingCookieAndMobileMeUsesBearer() throws Exception {
        var auth = mock(AuthService.class);
        var cookies = mock(SessionCookieService.class);
        var profile = new com.jitsimeet.api.auth.dto.UserProfileResponse(
            UUID.randomUUID(), "alice", "Alice", "爱丽丝", UserStatus.APPROVED, UserRole.USER, Instant.now());
        when(auth.login("alice", "secret")).thenReturn(new AuthService.LoginResult(profile, "mobile-session-credential"));
        when(auth.current("mobile-session-credential")).thenReturn(Optional.of(profile));
        var mvc = MockMvcBuilders.standaloneSetup(new AuthController(auth, mock(UserService.class), cookies, 3600)).build();

        mvc.perform(post("/auth/mobile/login").contentType("application/json")
                .content("{\"account\":\"alice\",\"password\":\"secret\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.tokenType").value("Bearer"))
            .andExpect(jsonPath("$.accessToken").value("mobile-session-credential"))
            .andExpect(jsonPath("$.profile.account").value("alice"));
        verify(cookies, never()).set(any(), anyString(), anyLong());

        mvc.perform(get("/auth/mobile/me").header("Authorization", "Bearer mobile-session-credential"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.account").value("alice"));
        verify(auth).current("mobile-session-credential");
    }

    @Test
    void mobileLogoutRevokesOnlyBearerCredentialAndDoesNotClearCookie() throws Exception {
        var auth = mock(AuthService.class);
        var cookies = mock(SessionCookieService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new AuthController(auth, mock(UserService.class), cookies, 3600)).build();

        mvc.perform(post("/auth/mobile/logout").header("Authorization", "Bearer this-mobile-session"))
            .andExpect(status().isOk());

        verify(auth).logout("this-mobile-session");
        verify(cookies, never()).clear(any());
    }

    @Test
    void mobileLogoutDoesNotAcceptCookieAsBearerCredential() throws Exception {
        var auth = mock(AuthService.class);
        var cookies = mock(SessionCookieService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new AuthController(auth, mock(UserService.class), cookies, 3600)).build();

        mvc.perform(post("/auth/mobile/logout").cookie(new jakarta.servlet.http.Cookie(
                SessionCookieService.COOKIE_NAME, "browser-cookie-session")))
            .andExpect(status().isOk());

        verify(auth).logout(null);
        verify(cookies, never()).clear(any());
    }

    @Test
    void controllerCanBeConstructedBySpringWithRegistrationService() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.addBeanFactoryPostProcessor(new PropertySourcesPlaceholderConfigurer());
            context.registerBean(AuthService.class, () -> mock(AuthService.class));
            context.registerBean(UserService.class, () -> mock(UserService.class));
            context.registerBean(SessionCookieService.class, () -> mock(SessionCookieService.class));
            context.registerBean(AuthController.class);
            context.refresh();

            assertNotNull(context.getBean(AuthController.class));
        }
    }

    @Test
    void registrationReturnsPendingProfileWithoutCreatingSession() throws Exception {
        var users = mock(UserService.class);
        var auth = mock(AuthService.class);
        var cookies = mock(SessionCookieService.class);
        var profile = new com.jitsimeet.api.auth.dto.UserProfileResponse(
            UUID.randomUUID(), "alice", "Alice", "爱丽丝", UserStatus.PENDING, UserRole.USER, Instant.now());
        when(users.register(any())).thenReturn(profile);
        var mvc = MockMvcBuilders.standaloneSetup(new AuthController(auth, users, cookies, 3600)).build();

        mvc.perform(post("/auth/register").contentType("application/json")
                .content("""
                    {"account":"alice","password":"strong-password-123","englishName":"Alice","chineseName":"爱丽丝"}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.role").value("USER"));
        verify(auth, never()).login(anyString(), anyString(), any());
        verify(cookies, never()).set(any(), anyString(), anyLong());
    }

    @Test
    void approvedUserGetsOpaqueRotatingSessionAndProfileOnly() {
        var users = mock(UserService.class);
        var sessions = mock(SessionRepository.class);
        var limiter = new LoginRateLimiter(100, 60, true);
        var service = new AuthService(users, sessions, limiter, 3600, true);
        var user = user(UserStatus.APPROVED);
        when(sessions.findActive(anyString(), any(Instant.class))).thenAnswer(invocation -> {
            var id=invocation.getArgument(0, String.class);
            return id.equals("attacker-guessed-session") ? Optional.empty() : Optional.of(new SessionRepository.Session(user.getId(), Instant.now().plusSeconds(60)));
        });
        when(users.findByNormalizedAccount("alice")).thenReturn(Optional.of(user));
        when(users.matchesPassword("secret", "hash")).thenReturn(true);
        when(users.profile(user)).thenReturn(new com.jitsimeet.api.auth.dto.UserProfileResponse(user.getId(), "alice", "Alice", "爱丽丝", UserStatus.APPROVED, UserRole.USER, Instant.now()));

        var first = service.login("alice", "secret", null);
        var second = service.login("alice", "secret", first.sessionId());

        assertNotEquals(first.sessionId(), second.sessionId());
        assertEquals(UserStatus.APPROVED, first.profile().status());
        assertFalse(first.toString().contains("hash"));
        verify(sessions, times(2)).create(anyString(), eq(user.getId()), any(Instant.class));
        verify(sessions).revoke(eq(first.sessionId()), any(Instant.class));
    }

    @Test
    void reLoginDoesNotRevokeSessionOwnedByAnotherUser() {
        var users=mock(UserService.class); var sessions=mock(SessionRepository.class);
        var user=user(UserStatus.APPROVED);
        when(users.findByNormalizedAccount("alice")).thenReturn(Optional.of(user));
        when(users.matchesPassword("secret","hash")).thenReturn(true);
        when(users.profile(user)).thenReturn(new com.jitsimeet.api.auth.dto.UserProfileResponse(user.getId(),"alice","Alice","爱丽丝",UserStatus.APPROVED,UserRole.USER,Instant.now()));
        var service=new AuthService(users,sessions,new LoginRateLimiter(10,60,true),3600,true);
        service.login("alice","secret","attacker-guessed-session");
        verify(sessions,never()).revoke(eq("attacker-guessed-session"),any(Instant.class));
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

    @Test
    void mobileLoginCreatesIndependentSessionInsteadOfRevokingExistingCookieSession() {
        var users = mock(UserService.class);
        var sessions = new InMemorySessionRepository();
        var user = user(UserStatus.APPROVED);
        when(users.findByNormalizedAccount("alice")).thenReturn(Optional.of(user));
        when(users.findById(user.getId())).thenReturn(Optional.of(user));
        when(users.matchesPassword("secret", "hash")).thenReturn(true);
        when(users.profile(user)).thenReturn(new com.jitsimeet.api.auth.dto.UserProfileResponse(
            user.getId(), "alice", "Alice", "爱丽丝", UserStatus.APPROVED, UserRole.USER, Instant.now()));
        var service = new AuthService(users, sessions, new LoginRateLimiter(20, 60, true), 3600, true);

        var cookieLogin = service.login("alice", "secret");
        var mobileLogin = service.login("alice", "secret");

        assertNotEquals(cookieLogin.sessionId(), mobileLogin.sessionId());
        assertTrue(service.current(cookieLogin.sessionId()).isPresent());
        assertTrue(service.current(mobileLogin.sessionId()).isPresent());
        service.logout(mobileLogin.sessionId());
        assertTrue(service.current(cookieLogin.sessionId()).isPresent());
        assertTrue(service.current(mobileLogin.sessionId()).isEmpty());
    }

    private static UserAccount user(UserStatus status) {
        var user = new UserAccount(); user.setId(UUID.randomUUID()); user.setAccount("alice");
        user.setNormalizedAccount("alice"); user.setPasswordHash("hash"); user.setEnglishName("Alice");
        user.setChineseName("爱丽丝"); user.setStatus(status); user.setRole(UserRole.USER); return user;
    }
}
