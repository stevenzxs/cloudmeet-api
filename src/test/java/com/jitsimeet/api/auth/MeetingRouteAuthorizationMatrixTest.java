package com.jitsimeet.api.auth;

import com.jitsimeet.api.auth.dto.UserProfileResponse;
import com.jitsimeet.api.controller.BannerLogoController;
import com.jitsimeet.api.controller.MeetingController;
import com.jitsimeet.api.dto.*;
import com.jitsimeet.api.exception.ApiExceptionHandler;
import com.jitsimeet.api.service.BannerLogoService;
import com.jitsimeet.api.service.MeetingService;
import com.jitsimeet.api.transcript.MeetingMinutesController;
import com.jitsimeet.api.transcript.MeetingMinutesService;
import com.jitsimeet.api.transcript.MinutesSummaryRequest;
import com.jitsimeet.api.transcript.TranscriptReadController;
import com.jitsimeet.api.transcript.TranscriptReadService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {MeetingController.class, BannerLogoController.class,
        TranscriptReadController.class, MeetingMinutesController.class},
        excludeAutoConfiguration = {org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration.class})
@ContextConfiguration(classes = MeetingRouteAuthorizationMatrixTest.MvcTestConfiguration.class)
@Import({CsrfConfiguration.class, MeetingRouteAuthorizationMatrixTest.MvcTestConfiguration.class,
        ApiExceptionHandler.class, MeetingController.class, BannerLogoController.class,
        TranscriptReadController.class, MeetingMinutesController.class})
@AutoConfigureMockMvc
class MeetingRouteAuthorizationMatrixTest {
    private static final String SESSION_COOKIE = "CM_SESSION";
    private final Map<String, UserProfileResponse> profiles = new java.util.concurrent.ConcurrentHashMap<>();

    @Autowired private MockMvc mvc;
    @org.springframework.boot.test.mock.mockito.MockBean private AuthService authService;
    @org.springframework.boot.test.mock.mockito.MockBean private MeetingService meetingService;
    @org.springframework.boot.test.mock.mockito.MockBean private BannerLogoService logoService;
    @org.springframework.boot.test.mock.mockito.MockBean private TranscriptReadService transcriptReadService;
    @org.springframework.boot.test.mock.mockito.MockBean private MeetingMinutesService meetingMinutesService;

    @Test
    void serverToServerHostRoleEndpointDoesNotRequireCsrfButOtherInternalPostsDo() throws Exception {
        mvc.perform(post("/internal/host-role/v1/check")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/internal/other/check")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void allRoutesRejectAnonymousAndEveryNonApprovedStatus() throws Exception {
        profiles.clear();
        when(authService.current(anyString())).thenAnswer(call -> Optional.ofNullable(profiles.get(call.getArgument(0))));
        for (Endpoint endpoint : endpoints()) {
            assertResult(endpoint, null, 403, null);
            for (UserStatus status : List.of(UserStatus.PENDING, UserStatus.REJECTED, UserStatus.DISABLED)) {
                String session = UUID.randomUUID().toString();
                profiles.put(session, profile(UUID.randomUUID(), status, UserRole.USER));
                assertResult(endpoint, session, 200, 40301);
            }
        }
        verifyNoInteractions(meetingService, logoService, transcriptReadService, meetingMinutesService);
    }

    @Test
    void approvedUserAndAdminReachEachControllerDownstreamAndCreatorSpoofIsIgnored() throws Exception {
        profiles.clear();
        when(authService.current(anyString())).thenAnswer(call -> Optional.ofNullable(profiles.get(call.getArgument(0))));
        UUID accountId = UUID.randomUUID();
        when(meetingService.listVisible(anyString())).thenReturn(List.of());
        when(meetingService.listHistory(anyString())).thenReturn(List.of());
        when(meetingService.createInstant(any(MeetingRequest.class), any())).thenReturn(null);
        when(meetingService.schedule(any(MeetingRequest.class), any())).thenReturn(null);
        doNothing().when(meetingService).cancel(anyString(), any());
        doNothing().when(meetingService).deleteHistory(anyString(), any());
        doNothing().when(meetingService).end(anyString(), any(EndMeetingRequest.class));
        doNothing().when(meetingService).participantJoined(anyString(), any(ParticipantPresenceRequest.class));
        when(meetingService.joinCheck(anyString(), any())).thenReturn(new JoinMeetingResponse("123456789", "Test", "RUNNING", Instant.now(), false));
        when(meetingService.hostToken(anyString(), any(HostTokenRequest.class), any())).thenReturn(new HostTokenResponse("token", Instant.now()));
        when(meetingService.getBanner(anyString())).thenReturn(null);
        when(meetingService.saveBanner(anyString(), any(MeetingBannerRequest.class)))
                .thenReturn(new MeetingBannerResponse(true, "Test", 20, "#000000", "sans-serif", "", "", 1));
        when(meetingService.isBannerWritable("123456789", "valid-host-key")).thenReturn(true);
        doNothing().when(logoService).put(anyString(), anyString(), anyString(), any(), any(), any());
        doNothing().when(logoService).delete(anyString(), anyString(), anyString(), any());
        when(transcriptReadService.read(anyString(), any(), any(), anyInt())).thenReturn(List.of());
        when(meetingMinutesService.read(anyString(), any())).thenReturn(
                new MeetingMinutesService.MinutesState("summary", 1, "IDLE", Instant.now(), null, Instant.now()));
        when(meetingMinutesService.setSummaryEnabled(anyString(), any(), anyBoolean())).thenReturn(
                new MeetingMinutesService.MinutesState("summary", 1, "IDLE", Instant.now(), null, Instant.now()));
        doNothing().when(meetingMinutesService).recordParticipantDisclosure(anyString(), any());

        for (UserRole role : List.of(UserRole.USER, UserRole.ADMIN)) {
            profiles.clear();
            String session = UUID.randomUUID().toString();
            profiles.put(session, profile(accountId, UserStatus.APPROVED, role));
            for (Endpoint endpoint : endpoints()) {
                clearInvocations(meetingService, logoService, transcriptReadService, meetingMinutesService);
                var result = mvc.perform(endpoint.approvedRequest().cookie(cookie(session))).andReturn();
                assertEquals(endpoint.successStatus, result.getResponse().getStatus(),
                        role + " " + endpoint.method + " " + endpoint.path + " expected success, body=" + result.getResponse().getContentAsString());
                verifyAction(endpoint.action, meetingService, logoService, accountId);
                verify(authService, atLeastOnce()).current(session);
            }
        }

        clearInvocations(meetingService, logoService, transcriptReadService, meetingMinutesService);
        String session = "creator-spoof-session";
        profiles.put(session, profile(accountId, UserStatus.APPROVED, UserRole.USER));
        mvc.perform(get("/open/desktop/meetings").queryParam("creatorId", "spoofed-creator").cookie(cookie(session))).andExpect(status().isOk());
        mvc.perform(get("/open/desktop/meetings/history").queryParam("creatorId", "spoofed-creator").cookie(cookie(session))).andExpect(status().isOk());
        verify(meetingService).listVisible(accountId.toString());
        verify(meetingService).listHistory(accountId.toString());
        verify(meetingService, never()).listVisible("spoofed-creator");
        verify(meetingService, never()).listHistory("spoofed-creator");
    }

    @Test
    void malformedOrUnknownSessionPrincipalIsRejectedBeforeController() throws Exception {
        profiles.clear();
        when(authService.current(anyString())).thenReturn(Optional.empty());
        for (Endpoint endpoint : endpoints()) {
            var result = mvc.perform(endpoint.approvedRequest().cookie(cookie("unknown-session"))).andReturn();
            assertEquals(403, result.getResponse().getStatus(), "unknown principal " + endpoint.method + " " + endpoint.path);
        }
        verifyNoInteractions(meetingService, logoService, transcriptReadService, meetingMinutesService);
    }

    @Test
    void nonApprovedPrincipalCannotReadTranscriptsOrMinutes() throws Exception {
        profiles.clear();
        String session = "pending-transcript-user";
        profiles.put(session, profile(UUID.randomUUID(), UserStatus.PENDING, UserRole.USER));
        when(authService.current(anyString())).thenAnswer(call -> Optional.ofNullable(profiles.get(call.getArgument(0))));

        for (var endpoint : endpoints().stream().filter(endpoint -> endpoint.action.startsWith("minutes")
                || endpoint.action.equals("transcripts")).toList()) {
            var response = mvc.perform(endpoint.approvedRequest().cookie(cookie(session))).andReturn().getResponse();
            assertEquals(200, response.getStatus(), endpoint.method + " " + endpoint.path);
            assertEquals(40301, apiCode(response.getContentAsString()));
        }
        verifyNoInteractions(transcriptReadService, meetingMinutesService);
    }

    @Test
    void minutesReadsAreNotCacheableAndMutationRoutesRequireCsrf() throws Exception {
        profiles.clear();
        String session = "approved-minutes-user";
        profiles.put(session, profile(UUID.randomUUID(), UserStatus.APPROVED, UserRole.USER));
        when(authService.current(anyString())).thenAnswer(call -> Optional.ofNullable(profiles.get(call.getArgument(0))));
        when(meetingMinutesService.read("123456789", "valid-host-key")).thenReturn(
                new MeetingMinutesService.MinutesState("summary", 1, "IDLE", Instant.now(), null, Instant.now()));

        var response = mvc.perform(get("/open/desktop/meetings/123456789/minutes")
                        .header("X-Host-Key", "valid-host-key").cookie(cookie(session)))
                .andReturn().getResponse();
        assertEquals(200, response.getStatus());
        assertTrue(response.getHeader("Cache-Control").contains("no-store"));

        mvc.perform(post("/open/desktop/meetings/123456789/minutes/summary")
                        .header("X-Host-Key", "valid-host-key").contentType("application/json")
                        .content("{\"enabled\":true}").cookie(cookie(session)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/open/desktop/meetings/123456789/minutes/disclosure")
                        .header("X-Host-Key", "valid-host-key").cookie(cookie(session)))
                .andExpect(status().isForbidden());
        verify(meetingMinutesService, never()).setSummaryEnabled(anyString(), any(), anyBoolean());
        verify(meetingMinutesService, never()).recordParticipantDisclosure(anyString(), any());
    }

    @Test
    void approvedPrincipalWithInvalidLogoHostKeyGetsOnlyTheHostKeyDenial() throws Exception {
        profiles.clear();
        String session = "approved-invalid-host-key";
        profiles.put(session, profile(UUID.randomUUID(), UserStatus.APPROVED, UserRole.USER));
        when(authService.current(anyString())).thenAnswer(call -> Optional.ofNullable(profiles.get(call.getArgument(0))));
        when(meetingService.isBannerWritable("123456789", "invalid-host-key")).thenReturn(false);

        var response = mvc.perform(get("/open/desktop/meetings/123456789/banner/logo-auth")
                .header("X-Host-Key", "invalid-host-key").cookie(cookie(session))).andReturn().getResponse();

        assertEquals(403, response.getStatus(), "approved identity should reach logo host-key gate");
        assertTrue(response.getContentAsString().isEmpty(), "logo-auth host-key denial is an empty 403 response");
        verify(meetingService).isBannerWritable("123456789", "invalid-host-key");
    }

    private void assertResult(Endpoint endpoint, String session, int status, Integer code) throws Exception {
        MockHttpServletRequestBuilder request = endpoint.request.get();
        if (session != null) request.cookie(cookie(session));
        var response = mvc.perform(request).andReturn().getResponse();
        assertEquals(status, response.getStatus(), (session == null ? "anonymous" : "non-approved") + " " + endpoint.method + " " + endpoint.path);
        if (code != null) assertEquals(code, apiCode(response.getContentAsString()), "body code " + endpoint.method + " " + endpoint.path);
    }

    private List<Endpoint> endpoints() {
        return List.of(
                ep("GET", "/open/desktop/meetings", get("/open/desktop/meetings").queryParam("creatorId", "spoofed-creator"), 200, "list"),
                ep("GET", "/open/desktop/meetings/history", get("/open/desktop/meetings/history").queryParam("creatorId", "spoofed-creator"), 200, "history"),
                ep("POST", "/open/desktop/meetings", csrf(post("/open/desktop/meetings")).contentType("application/json").content("{\"roomName\":\"123456789\",\"subject\":\"Test\",\"hostKey\":\"test-key\"}"), 200, "create"),
                ep("POST", "/open/desktop/meetings/schedule", csrf(post("/open/desktop/meetings/schedule")).contentType("application/json").content("{\"roomName\":\"123456789\",\"subject\":\"Test\",\"hostKey\":\"test-key\",\"scheduledStartTime\":\"2030-01-01T00:00:00Z\",\"durationMinutes\":30}"), 200, "schedule"),
                ep("DELETE", "/open/desktop/meetings/{roomName}", csrf(delete("/open/desktop/meetings/123456789")), 200, "cancel"),
                ep("DELETE", "/open/desktop/meetings/{roomName}/history", csrf(delete("/open/desktop/meetings/123456789/history")), 200, "deleteHistory"),
                ep("POST", "/open/desktop/meetings/{roomName}/end", csrf(post("/open/desktop/meetings/123456789/end")).contentType("application/json").content("{\"hostKey\":\"test-key\"}"), 200, "end"),
                ep("POST", "/open/desktop/meetings/{roomName}/participants/join", csrf(post("/open/desktop/meetings/123456789/participants/join")).contentType("application/json").content("{\"participantId\":\"participant-1\"}"), 200, "participant"),
                ep("POST", "/open/desktop/meetings/{roomName}/join-check", csrf(post("/open/desktop/meetings/123456789/join-check")).contentType("application/json").content("{}"), 200, "joinCheck"),
                ep("POST", "/open/desktop/meetings/{roomName}/host-token", csrf(post("/open/desktop/meetings/123456789/host-token")).contentType("application/json").content("{\"hostKey\":\"test-key\"}"), 200, "hostToken"),
                ep("GET", "/open/desktop/meetings/{roomName}/banner", get("/open/desktop/meetings/123456789/banner"), 204, "banner"),
                ep("POST", "/open/desktop/meetings/{roomName}/banner", csrf(post("/open/desktop/meetings/123456789/banner")).contentType("application/json").content("{\"hostKey\":\"test-key\",\"visible\":true,\"updatedAt\":1,\"fontSize\":20}"), 200, "saveBanner"),
                ep("GET", "/open/desktop/meetings/{roomName}/banner/logo-auth", get("/open/desktop/meetings/123456789/banner/logo-auth").header("X-Host-Key", "valid-host-key"), 200, "logoAuth"),
                ep("PUT", "/open/desktop/meetings/{roomName}/banner/logos/{scope}/{fileName}", csrf(put("/open/desktop/meetings/123456789/banner/logos/library/logo.png")).header("X-Host-Key", "valid-host-key").contentType("image/png").content(new byte[]{1}), 204, "logoPut"),
                ep("DELETE", "/open/desktop/meetings/{roomName}/banner/logos/{scope}/{fileName}", csrf(delete("/open/desktop/meetings/123456789/banner/logos/library/logo.png")).header("X-Host-Key", "valid-host-key"), 204, "logoDelete"),
                ep("GET", "/open/desktop/meetings/{roomName}/transcripts", get("/open/desktop/meetings/123456789/transcripts").header("X-Host-Key", "valid-host-key"), 200, "transcripts"),
                ep("GET", "/open/desktop/meetings/{roomName}/minutes", get("/open/desktop/meetings/123456789/minutes").header("X-Host-Key", "valid-host-key"), 200, "minutesRead"),
                ep("POST", "/open/desktop/meetings/{roomName}/minutes/summary", csrf(post("/open/desktop/meetings/123456789/minutes/summary")).header("X-Host-Key", "valid-host-key").contentType("application/json").content("{\"enabled\":true}"), 200, "minutesToggle"),
                ep("POST", "/open/desktop/meetings/{roomName}/minutes/disclosure", csrf(post("/open/desktop/meetings/123456789/minutes/disclosure")).header("X-Host-Key", "valid-host-key"), 204, "minutesDisclosure"));
    }

    private Endpoint ep(String method, String path, MockHttpServletRequestBuilder request, int successStatus, String action) {
        return new Endpoint(method, path, () -> request, successStatus, action);
    }

    private void verifyAction(String action, MeetingService meetings, BannerLogoService logos, UUID id) {
        switch (action) {
            case "list" -> verify(meetings).listVisible(id.toString());
            case "history" -> verify(meetings).listHistory(id.toString());
            case "create" -> verify(meetings).createInstant(any(MeetingRequest.class), argThat(u -> id.equals(u.getId())));
            case "schedule" -> verify(meetings).schedule(any(MeetingRequest.class), argThat(u -> id.equals(u.getId())));
            case "cancel" -> verify(meetings).cancel("123456789", null);
            case "deleteHistory" -> verify(meetings).deleteHistory("123456789", null);
            case "end" -> verify(meetings).end(eq("123456789"), any(EndMeetingRequest.class));
            case "participant" -> verify(meetings).participantJoined(eq("123456789"), any(ParticipantPresenceRequest.class));
            case "joinCheck" -> verify(meetings).joinCheck(eq("123456789"), any(JoinMeetingRequest.class));
            case "hostToken" -> verify(meetings).hostToken(eq("123456789"), any(HostTokenRequest.class), argThat(u -> id.equals(u.getId())));
            case "banner" -> verify(meetings).getBanner("123456789");
            case "saveBanner" -> verify(meetings).saveBanner(eq("123456789"), any(MeetingBannerRequest.class));
            case "logoAuth" -> verify(meetings).isBannerWritable("123456789", "valid-host-key");
            case "logoPut" -> verify(logos).put(eq("123456789"), eq("library"), eq("logo.png"), eq("valid-host-key"), any(), eq("image/png;charset=UTF-8"));
            case "logoDelete" -> verify(logos).delete("123456789", "library", "logo.png", "valid-host-key");
            case "transcripts" -> verify(transcriptReadService).read("123456789", "valid-host-key", null, 200);
            case "minutesRead" -> verify(meetingMinutesService).read("123456789", "valid-host-key");
            case "minutesToggle" -> verify(meetingMinutesService).setSummaryEnabled("123456789", "valid-host-key", true);
            case "minutesDisclosure" -> verify(meetingMinutesService).recordParticipantDisclosure("123456789", "valid-host-key");
            default -> fail("Missing downstream verification for " + action);
        }
    }

    private static MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder request) {
        return request.cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "csrf-test-token")).header("X-XSRF-TOKEN", "csrf-test-token");
    }

    private static jakarta.servlet.http.Cookie cookie(String session) { return new jakarta.servlet.http.Cookie(SESSION_COOKIE, session); }
    private UserProfileResponse profile(UUID id, UserStatus status, UserRole role) { return new UserProfileResponse(id, "acct", "Trusted", "可信", status, role, Instant.now()); }
    private int apiCode(String body) { try { return new com.fasterxml.jackson.databind.ObjectMapper().readTree(body).path("code").asInt(-1); } catch (Exception e) { return -1; } }

    private record Endpoint(String method, String path, Supplier<MockHttpServletRequestBuilder> request, int successStatus, String action) {
        MockHttpServletRequestBuilder approvedRequest() { return request.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @org.springframework.boot.autoconfigure.SpringBootApplication
    static class MvcTestConfiguration {
        @Bean CurrentUser currentUser() { return new CurrentUser(); }
        @Bean SessionAuthenticationFilter sessionAuthenticationFilter(AuthService authService) { return new SessionAuthenticationFilter(authService, new SessionCookieService()); }
    }
}
