package com.jitsimeet.api.auth;

import com.jitsimeet.api.auth.dto.UserProfileResponse;
import com.jitsimeet.api.controller.BannerLogoController;
import com.jitsimeet.api.controller.MeetingController;
import com.jitsimeet.api.exception.ApiExceptionHandler;
import com.jitsimeet.api.service.BannerLogoService;
import com.jitsimeet.api.service.MeetingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {MeetingController.class, BannerLogoController.class},
        excludeAutoConfiguration = {org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration.class})
@ContextConfiguration(classes = MeetingRouteAuthorizationMatrixTest.MvcTestConfiguration.class)
@Import({CsrfConfiguration.class, MeetingRouteAuthorizationMatrixTest.MvcTestConfiguration.class,
        ApiExceptionHandler.class, MeetingController.class, BannerLogoController.class})
@AutoConfigureMockMvc
class MeetingRouteAuthorizationMatrixTest {
    private static final String SESSION_COOKIE = "CM_SESSION";
    private final Map<String, UserProfileResponse> profiles = new java.util.concurrent.ConcurrentHashMap<>();

    @Autowired private MockMvc mvc;
    @org.springframework.boot.test.mock.mockito.MockBean private AuthService authService;
    @org.springframework.boot.test.mock.mockito.MockBean private MeetingService meetingService;
    @org.springframework.boot.test.mock.mockito.MockBean private BannerLogoService logoService;

    @Test
    void allMeetingRoutesRejectAnonymousAndEveryNonApprovedStatus() throws Exception {
        profiles.clear();
        when(authService.current(anyString())).thenAnswer(invocation -> Optional.ofNullable(profiles.get(invocation.getArgument(0))));
        for (Endpoint endpoint : endpoints()) {
            mvc.perform(endpoint.request()).andExpect(result -> assertEquals(403, result.getResponse().getStatus(),
                    "anonymous " + endpoint.method() + " " + endpoint.path()));
            for (UserStatus status : List.of(UserStatus.PENDING, UserStatus.REJECTED, UserStatus.DISABLED)) {
                String session = UUID.randomUUID().toString();
                profiles.put(session, profile(UUID.randomUUID(), status, UserRole.USER));
                var response = mvc.perform(endpoint.request().cookie(new jakarta.servlet.http.Cookie(SESSION_COOKIE, session))).andReturn().getResponse();
                assertNotEquals(403, response.getStatus(), "Expected session to authenticate before controller guard; " + endpoint.method() + " " + endpoint.path());
                assertEquals(40301, apiErrorCode(response.getContentAsString()), "non-approved profile must hit CurrentUser guard; " + endpoint.method() + " " + endpoint.path());
            }
        }
        verifyNoInteractions(meetingService, logoService);
    }

    @Test
    void approvedUserAndAdminPassAccountGateForEveryRouteAndCreatorSpoofIsIgnored() throws Exception {
        profiles.clear();
        when(authService.current(anyString())).thenAnswer(invocation -> Optional.ofNullable(profiles.get(invocation.getArgument(0))));
        UUID accountId = UUID.randomUUID();
        for (UserRole role : List.of(UserRole.USER, UserRole.ADMIN)) {
            profiles.clear();
            String session = UUID.randomUUID().toString();
            profiles.put(session, profile(accountId, UserStatus.APPROVED, role));
            for (Endpoint endpoint : endpoints()) {
                var response = mvc.perform(endpoint.request().cookie(new jakarta.servlet.http.Cookie(SESSION_COOKIE, session)))
                        .andReturn().getResponse();
                // logo-auth can correctly reject a valid approved non-owner at its separate host-key gate.
                if (endpoint.path().endsWith("/banner/logo-auth")) {
                    assertTrue(response.getStatus() == 200 || response.getStatus() == 403,
                            role + " unexpected response at " + endpoint.path() + ": " + response.getStatus());
                } else if (endpoint.path().contains("/banner/logos/")) {
                    assertTrue(response.getStatus() != 403 || apiErrorCode(response.getContentAsString()) != 40301,
                            role + " rejected by approved-user guard at " + endpoint.method() + " " + endpoint.path());
                } else {
                    assertNotEquals(40301, apiErrorCode(response.getContentAsString()), role + " account-forbidden at " + endpoint.method() + " " + endpoint.path());
                }
            }
        }

        String session = "creator-spoof-session";
        profiles.put(session, profile(accountId, UserStatus.APPROVED, UserRole.USER));
        mvc.perform(get("/open/desktop/meetings").queryParam("creatorId", "spoofed-creator")
                .cookie(new jakarta.servlet.http.Cookie(SESSION_COOKIE, session))).andExpect(status().isOk());
        mvc.perform(get("/open/desktop/meetings/history").queryParam("creatorId", "spoofed-creator")
                .cookie(new jakarta.servlet.http.Cookie(SESSION_COOKIE, session))).andExpect(status().isOk());
        verify(meetingService, atLeastOnce()).listVisible(accountId.toString());
        verify(meetingService, atLeastOnce()).listHistory(accountId.toString());
        verify(meetingService, never()).listVisible("spoofed-creator");
        verify(meetingService, never()).listHistory("spoofed-creator");
    }

    @Test
    void legacyHostTokenServiceEntryPointFailsClosedWithoutTokenIssuance() {
        var tokenService = mock(com.jitsimeet.api.service.JitsiTokenService.class);
        var service = new MeetingService(mock(com.jitsimeet.api.mapper.MeetingMapper.class),
                mock(com.jitsimeet.api.mapper.MeetingBannerMapper.class), tokenService,
                mock(com.jitsimeet.api.service.CreatorRecoveryService.class), mock(com.jitsimeet.api.service.HostAuthorityFence.class));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> service.hostToken("123456789", null));
        verifyNoInteractions(tokenService);
    }

    private List<Endpoint> endpoints() {
        return List.of(
                new Endpoint("GET", "/open/desktop/meetings", () -> get("/open/desktop/meetings").queryParam("creatorId", "spoofed-creator")),
                new Endpoint("GET", "/open/desktop/meetings/history", () -> get("/open/desktop/meetings/history").queryParam("creatorId", "spoofed-creator")),
                new Endpoint("POST", "/open/desktop/meetings", () -> csrf(post("/open/desktop/meetings")).contentType("application/json").content("{\"roomName\":\"123456789\",\"subject\":\"Test\",\"hostKey\":\"test-key\"}")),
                new Endpoint("POST", "/open/desktop/meetings/schedule", () -> csrf(post("/open/desktop/meetings/schedule")).contentType("application/json").content("{\"roomName\":\"123456789\",\"subject\":\"Test\",\"hostKey\":\"test-key\",\"scheduledStartTime\":\"2030-01-01T00:00:00Z\",\"durationMinutes\":30}")),
                new Endpoint("DELETE", "/open/desktop/meetings/{roomName}", () -> csrf(delete("/open/desktop/meetings/123456789"))),
                new Endpoint("DELETE", "/open/desktop/meetings/{roomName}/history", () -> csrf(delete("/open/desktop/meetings/123456789/history"))),
                new Endpoint("POST", "/open/desktop/meetings/{roomName}/end", () -> csrf(post("/open/desktop/meetings/123456789/end")).contentType("application/json").content("{\"hostKey\":\"test-key\"}")),
                new Endpoint("POST", "/open/desktop/meetings/{roomName}/participants/join", () -> csrf(post("/open/desktop/meetings/123456789/participants/join")).contentType("application/json").content("{\"participantId\":\"participant-1\"}")),
                new Endpoint("POST", "/open/desktop/meetings/{roomName}/join-check", () -> csrf(post("/open/desktop/meetings/123456789/join-check")).contentType("application/json").content("{}")),
                new Endpoint("POST", "/open/desktop/meetings/{roomName}/host-token", () -> csrf(post("/open/desktop/meetings/123456789/host-token")).contentType("application/json").content("{\"hostKey\":\"test-key\"}")),
                new Endpoint("GET", "/open/desktop/meetings/{roomName}/banner", () -> get("/open/desktop/meetings/123456789/banner")),
                new Endpoint("POST", "/open/desktop/meetings/{roomName}/banner", () -> csrf(post("/open/desktop/meetings/123456789/banner")).contentType("application/json").content("{\"hostKey\":\"test-key\",\"visible\":true,\"updatedAt\":1,\"fontSize\":20}")),
                new Endpoint("GET", "/open/desktop/meetings/{roomName}/banner/logo-auth", () -> get("/open/desktop/meetings/123456789/banner/logo-auth")),
                new Endpoint("PUT", "/open/desktop/meetings/{roomName}/banner/logos/{scope}/{fileName}", () -> csrf(put("/open/desktop/meetings/123456789/banner/logos/library/logo.png")).contentType("image/png").content(new byte[]{1})),
                new Endpoint("DELETE", "/open/desktop/meetings/{roomName}/banner/logos/{scope}/{fileName}", () -> csrf(delete("/open/desktop/meetings/123456789/banner/logos/library/logo.png"))));
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder csrf(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) {
        return request.cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "csrf-test-token"))
                .header("X-XSRF-TOKEN", "csrf-test-token");
    }

    private UserProfileResponse profile(UUID id, UserStatus status, UserRole role) {
        return new UserProfileResponse(id, "acct", "Trusted", "可信", status, role, Instant.now());
    }

    private int apiErrorCode(String body) {
        try { return new com.fasterxml.jackson.databind.ObjectMapper().readTree(body).path("code").asInt(-1); }
        catch (Exception ignored) { return -1; }
    }

    private record Endpoint(String method, String path, Supplier<org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder> factory) {
        org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request() { return factory.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @org.springframework.boot.autoconfigure.SpringBootApplication
    static class MvcTestConfiguration {
        @Bean CurrentUser currentUser() { return new CurrentUser(); }
        @Bean SessionAuthenticationFilter sessionAuthenticationFilter(AuthService authService) {
            return new SessionAuthenticationFilter(authService, new SessionCookieService());
        }
    }
}
