package com.jitsimeet.api.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jitsimeet.api.admin.dto.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import com.jitsimeet.api.auth.UserRole;
import com.jitsimeet.api.auth.UserStatus;
import com.jitsimeet.api.auth.dto.UserProfileResponse;
import java.time.Instant;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.mockito.Mockito.*;

class AiProviderSettingsContractTest {
    @Test
    void internalAsrResponseContainsOnlyRuntimeAsrFields() throws Exception {
        AiProviderSettingsService settings = mock(AiProviderSettingsService.class);
        when(settings.getInternalAsrConfig()).thenReturn(new InternalAsrConfig(true, "asr-secret", "ws-1", "asr-model"));
        var mvc = MockMvcBuilders.standaloneSetup(new AdminAiSettingsController(settings)).build();

        mvc.perform(get("/internal/jigasi/v1/asr-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.apiKey").value("asr-secret"))
                .andExpect(jsonPath("$.workspaceId").value("ws-1"))
                .andExpect(jsonPath("$.model").value("asr-model"))
                .andExpect(jsonPath("$.source").doesNotExist())
                .andExpect(jsonPath("$.minutesApiKey").doesNotExist())
                .andExpect(jsonPath("$.servicePlan").value("BAILIAN"))
                .andExpect(jsonPath("$.directToken").doesNotExist());
    }

    @Test
    void internalAsrIsEnabledWhenSavedCredentialsAndWorkspaceExist() {
        var repository = mock(AiProviderSettingsRepository.class);
        when(repository.findProvider("asr")).thenReturn(java.util.Map.of(
                "apiKey", "saved-secret", "workspaceId", "saved-ws"));
        var service = new AiProviderSettingsService(repository, new AiProviderSettingsProperties());

        var config = service.getInternalAsrConfig();

        org.junit.jupiter.api.Assertions.assertTrue(config.enabled());
        org.junit.jupiter.api.Assertions.assertEquals("saved-ws", config.workspaceId());
    }

    @Test
    void internalAsrRemainsDisabledWhenSavedCredentialsAreIncomplete() {
        var repository = mock(AiProviderSettingsRepository.class);
        when(repository.findProvider("asr")).thenReturn(java.util.Map.of("workspaceId", "saved-ws"));
        var service = new AiProviderSettingsService(repository, new AiProviderSettingsProperties());

        org.junit.jupiter.api.Assertions.assertFalse(service.getInternalAsrConfig().enabled());
    }

    @Test
    void malformedMinutesEndpointRejectedBeforeSave() throws Exception {
        AiProviderSettingsService settings = new AiProviderSettingsService(mock(AiProviderSettingsRepository.class), new AiProviderSettingsProperties());
        var mvc = MockMvcBuilders.standaloneSetup(new AdminAiSettingsController(settings)).build();

        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserProfileResponse(UUID.randomUUID(), "admin", "Admin", "管理员", UserStatus.APPROVED, UserRole.ADMIN, Instant.now()), null));
        try { mvc.perform(put("/admin/system/ai-settings/minutes").contentType(MediaType.APPLICATION_JSON)
                        .content(new ObjectMapper().writeValueAsString(new MinutesSettingsUpdate("", "http://bad", "model"))))
                .andExpect(status().isBadRequest()); }
        finally { SecurityContextHolder.clearContext(); }
    }

    @Test
    void adminViewDoesNotSerializeComposeOrOverrideSecret() throws Exception {
        var repository = mock(AiProviderSettingsRepository.class);
        when(repository.findProvider("asr")).thenReturn(java.util.Map.of("apiKey", "db-secret"));
        when(repository.findProvider("minutes")).thenReturn(java.util.Map.of());
        var defaults = new AiProviderSettingsProperties(); defaults.setMinutesApiKey("compose-secret");
        var service = new AiProviderSettingsService(repository, defaults);
        var mvc = MockMvcBuilders.standaloneSetup(new AdminAiSettingsController(service)).build();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserProfileResponse(UUID.randomUUID(), "admin", "Admin", "管理员", UserStatus.APPROVED, UserRole.ADMIN, Instant.now()), null));
        try {
            mvc.perform(get("/admin/system/ai-settings")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.asr.secretConfigured").value(true))
                    .andExpect(jsonPath("$.minutes.secretConfigured").value(true))
                    .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("db-secret"))))
                    .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("compose-secret"))));
        } finally { SecurityContextHolder.clearContext(); }
    }

    @Test
    void nonAdminCannotReadOrMutateAdminSettings() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new AdminAiSettingsController(mock(AiProviderSettingsService.class))).build();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserProfileResponse(UUID.randomUUID(), "user", "User", "用户", UserStatus.APPROVED, UserRole.USER, Instant.now()), null));
        try {
            try { mvc.perform(get("/admin/system/ai-settings")); org.junit.jupiter.api.Assertions.fail("Expected admin denial"); }
            catch (jakarta.servlet.ServletException expected) { org.junit.jupiter.api.Assertions.assertTrue(expected.getCause() instanceof org.springframework.security.access.AccessDeniedException); }
            try { mvc.perform(delete("/admin/system/ai-settings/asr")); org.junit.jupiter.api.Assertions.fail("Expected admin denial"); }
            catch (jakarta.servlet.ServletException expected) { org.junit.jupiter.api.Assertions.assertTrue(expected.getCause() instanceof org.springframework.security.access.AccessDeniedException); }
            try { mvc.perform(put("/admin/system/ai-settings/unified").contentType(MediaType.APPLICATION_JSON).content("{}")); org.junit.jupiter.api.Assertions.fail("Expected admin denial"); }
            catch (jakarta.servlet.ServletException expected) { org.junit.jupiter.api.Assertions.assertTrue(expected.getCause() instanceof org.springframework.security.access.AccessDeniedException); }
        } finally { SecurityContextHolder.clearContext(); }
    }

    @Test
    void blankAsrKeyPreservesOverrideAndClearRestoresDefaults() {
        var repository = mock(AiProviderSettingsRepository.class);
        when(repository.findProvider("asr")).thenReturn(java.util.Map.of("workspaceId", "saved-ws", "model", "saved-model"));
        var defaults = new AiProviderSettingsProperties(); defaults.setAsrApiKey("compose-key");
        var service = new AiProviderSettingsService(repository, defaults);
        service.saveAsrOverride(new AsrSettingsUpdate("", "new-ws", "new-model"));
        verify(repository, never()).upsert(eq("asr"), eq("apiKey"), anyString(), any());
        verify(repository).upsert(eq("asr"), eq("workspaceId"), eq("new-ws"), any());
        service.clearAsrOverride();
        verify(repository).clear("asr", null);
        when(repository.findProvider("asr")).thenReturn(java.util.Map.of());
        org.junit.jupiter.api.Assertions.assertEquals("compose-key", service.getInternalAsrConfig().apiKey());
    }

    @Test
    void invalidWorkspaceAndBlankModelAreRejected() {
        var repository = mock(AiProviderSettingsRepository.class);
        var service = new AiProviderSettingsService(repository, new AiProviderSettingsProperties());
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.saveAsrOverride(new AsrSettingsUpdate("key", "invalid.workspace", "model")));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.saveAsrOverride(new AsrSettingsUpdate("key", "workspace-1", " ")));
    }

    @Test
    void servicePlanAdminContractReadsWritesAndClearsWithoutToken() throws Exception {
        var repository = mock(AiProviderSettingsRepository.class);
        when(repository.findProvider("service-plan")).thenReturn(java.util.Map.of(
                "plan", "MEETING_MANAGEMENT",
                "asrWebSocketUrl", "wss://asr.example.test/v1/asr/stream/direct",
                "summaryUrl", "http://ai.example.test/v1/ai/summary",
                "minutesUrl", "http://ai.example.test/v1/ai/minutes"));
        when(repository.hasRunningMeeting()).thenReturn(false);
        when(repository.hasRunningMeeting()).thenReturn(false);
        var service = new AiProviderSettingsService(repository, new AiProviderSettingsProperties());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserProfileResponse(UUID.randomUUID(), "admin", "Admin", "管理员", UserStatus.APPROVED, UserRole.ADMIN, Instant.now()), null));
        var mvc = MockMvcBuilders.standaloneSetup(new AdminAiSettingsController(service)).build();
        try {
            mvc.perform(get("/admin/system/ai-settings"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.servicePlan.plan").value("MEETING_MANAGEMENT"))
                    .andExpect(jsonPath("$.servicePlan.asrWebSocketUrl").value("wss://asr.example.test/v1/asr/stream/direct"))
                    .andExpect(jsonPath("$.servicePlan.directToken").doesNotExist());
            mvc.perform(put("/admin/system/ai-settings/service-plan").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"plan\":\"MEETING_MANAGEMENT\",\"asrWebSocketUrl\":\"wss://asr.example.test/v1/asr/stream/direct\",\"summaryUrl\":\"http://ai.example.test/v1/ai/summary\",\"minutesUrl\":\"http://ai.example.test/v1/ai/minutes\"}"))
                    .andExpect(status().isNoContent());
            mvc.perform(get("/admin/system/ai-settings"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.servicePlan.source").value("admin"));
            verify(repository).upsert(eq("service-plan"), eq("plan"), eq("MEETING_MANAGEMENT"), any(UUID.class));
            verify(repository).upsert(eq("service-plan"), eq("asrWebSocketUrl"), eq("wss://asr.example.test/v1/asr/stream/direct"), any(UUID.class));
            mvc.perform(delete("/admin/system/ai-settings/service-plan")).andExpect(status().isNoContent());
            verify(repository).clear(eq("service-plan"), any(UUID.class));
        } finally { SecurityContextHolder.clearContext(); }
    }

    @Test
    void servicePlanRejectsInvalidEndpointsBeforeAnyWrites() {
        var repository = mock(AiProviderSettingsRepository.class);
        when(repository.findProvider("service-plan")).thenReturn(java.util.Map.of());
        when(repository.hasRunningMeeting()).thenReturn(false);
        when(repository.hasRunningMeeting()).thenReturn(false);
        var service = new AiProviderSettingsService(repository, new AiProviderSettingsProperties());
        var mvc = MockMvcBuilders.standaloneSetup(new AdminAiSettingsController(service)).build();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserProfileResponse(UUID.randomUUID(), "admin", "Admin", "管理员", UserStatus.APPROVED, UserRole.ADMIN, Instant.now()), null));
        try {
            mvc.perform(put("/admin/system/ai-settings/service-plan").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"plan\":\"MEETING_MANAGEMENT\",\"asrWebSocketUrl\":\"http://asr.example.test/stream\",\"summaryUrl\":\"http://ai.example.test/v1/ai/summary\",\"minutesUrl\":\"http://ai.example.test/v1/ai/minutes\"}"))
                    .andExpect(status().isBadRequest());
        } catch (Exception e) { throw new AssertionError(e); }
        finally { SecurityContextHolder.clearContext(); }
        verify(repository, never()).upsert(eq("service-plan"), anyString(), anyString(), any());
    }

    @Test
    void servicePlanUpdateAndClearAreRejectedWhileAnyVideoMeetingIsRunning() throws Exception {
        var repository = mock(AiProviderSettingsRepository.class);
        when(repository.findProvider("service-plan")).thenReturn(java.util.Map.of());
        when(repository.hasRunningMeeting()).thenReturn(true);
        var service = new AiProviderSettingsService(repository, new AiProviderSettingsProperties());
        var mvc = MockMvcBuilders.standaloneSetup(new AdminAiSettingsController(service)).build();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserProfileResponse(UUID.randomUUID(), "admin", "Admin", "管理员", UserStatus.APPROVED, UserRole.ADMIN, Instant.now()), null));
        try {
            mvc.perform(put("/admin/system/ai-settings/service-plan").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"plan\":\"BAILIAN\"}"))
                    .andExpect(status().isConflict());
            mvc.perform(delete("/admin/system/ai-settings/service-plan"))
                    .andExpect(status().isConflict());
        } finally { SecurityContextHolder.clearContext(); }
        verify(repository, never()).upsert(eq("service-plan"), anyString(), anyString(), any());
        verify(repository, never()).clear(eq("service-plan"), any());
    }

    @Test
    void unifiedAiSettingsEndpointAcceptsCombinedRequestAndKeepsSecretsOutOfResponse() throws Exception {
        var repository = mock(AiProviderSettingsRepository.class);
        when(repository.findProvider(anyString())).thenReturn(java.util.Map.of());
        when(repository.hasRunningMeeting()).thenReturn(false);
        var service = new AiProviderSettingsService(repository, new AiProviderSettingsProperties());
        var mvc = MockMvcBuilders.standaloneSetup(new AdminAiSettingsController(service)).build();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserProfileResponse(UUID.randomUUID(), "admin", "Admin", "管理员", UserStatus.APPROVED, UserRole.ADMIN, Instant.now()), null));
        try {
            mvc.perform(put("/admin/system/ai-settings/unified").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"plan\":\"BAILIAN\",\"asrApiKey\":\"asr-secret\",\"asrWorkspaceId\":\"ws-1\",\"asrModel\":\"asr-model\",\"minutesApiKey\":\"minutes-secret\",\"minutesEndpoint\":\"https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions\",\"minutesModel\":\"qwen-model\"}"))
                    .andExpect(status().isNoContent());
            verify(repository).upsert(eq("asr"), eq("apiKey"), eq("asr-secret"), any(UUID.class));
            verify(repository).upsert(eq("minutes"), eq("apiKey"), eq("minutes-secret"), any(UUID.class));
            verify(repository, atLeastOnce()).upsert(eq("asr"), anyString(), anyString(), any(UUID.class));
            verify(repository, atLeastOnce()).upsert(eq("minutes"), anyString(), anyString(), any(UUID.class));
        } finally { SecurityContextHolder.clearContext(); }
    }

    @Test
    void everyAiSettingsWriteIsRejectedWhileAnyMeetingRuns() throws Exception {
        var repository = mock(AiProviderSettingsRepository.class);
        when(repository.hasRunningMeeting()).thenReturn(true);
        var service = new AiProviderSettingsService(repository, new AiProviderSettingsProperties());
        var mvc = MockMvcBuilders.standaloneSetup(new AdminAiSettingsController(service)).build();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new UserProfileResponse(UUID.randomUUID(), "admin", "Admin", "管理员", UserStatus.APPROVED, UserRole.ADMIN, Instant.now()), null));
        try {
            mvc.perform(put("/admin/system/ai-settings/unified").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"plan\":\"BAILIAN\",\"asrWorkspaceId\":\"ws-1\",\"asrModel\":\"asr-model\",\"minutesEndpoint\":\"https://example.test/chat\",\"minutesModel\":\"qwen-model\"}"))
                    .andExpect(status().isConflict());
            mvc.perform(put("/admin/system/ai-settings/asr").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"workspaceId\":\"ws-1\",\"model\":\"asr-model\"}"))
                    .andExpect(status().isConflict());
            mvc.perform(put("/admin/system/ai-settings/minutes").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"endpoint\":\"https://example.test/chat\",\"model\":\"qwen-model\"}"))
                    .andExpect(status().isConflict());
            mvc.perform(delete("/admin/system/ai-settings/asr")).andExpect(status().isConflict());
            mvc.perform(delete("/admin/system/ai-settings/minutes")).andExpect(status().isConflict());
        } finally { SecurityContextHolder.clearContext(); }
        verify(repository, never()).upsert(anyString(), anyString(), anyString(), any());
        verify(repository, never()).clear(anyString(), any());
    }

    @Test
    void unifiedSettingsPreserveBlankSecretsAndRejectInvalidPayloadBeforeWrites() {
        var repository = mock(AiProviderSettingsRepository.class);
        when(repository.findProvider("asr")).thenReturn(java.util.Map.of("apiKey", "old-asr", "workspaceId", "old-ws", "model", "old-asr-model"));
        when(repository.findProvider("minutes")).thenReturn(java.util.Map.of("apiKey", "old-minutes", "endpoint", "https://old.example.test/chat", "model", "old-minutes-model"));
        when(repository.findProvider("service-plan")).thenReturn(java.util.Map.of("plan", "BAILIAN"));
        when(repository.hasRunningMeeting()).thenReturn(false);
        var service = new AiProviderSettingsService(repository, new AiProviderSettingsProperties());
        service.saveUnifiedSettings(new UnifiedAiSettingsUpdate("BAILIAN", " ", "new-ws", "new-asr-model",
                "", "https://new.example.test/chat", "new-minutes-model", null, null, null));
        verify(repository, never()).upsert(eq("asr"), eq("apiKey"), anyString(), any());
        verify(repository, never()).upsert(eq("minutes"), eq("apiKey"), anyString(), any());

        reset(repository);
        when(repository.findProvider(anyString())).thenReturn(java.util.Map.of());
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.saveUnifiedSettings(new UnifiedAiSettingsUpdate("BAILIAN", null, "bad.workspace", "model",
                        null, "http://insecure.example.test/chat", "model", null, null, null)));
        verify(repository, never()).upsert(anyString(), anyString(), anyString(), any());
    }

    @Test
    void unifiedSettingsAreConsumedByAsrAndMinutesRuntimeReaders() {
        var repository = mock(AiProviderSettingsRepository.class);
        when(repository.findProvider("asr")).thenReturn(java.util.Map.of(
                "apiKey", "saved-asr", "workspaceId", "workspace-9", "model", "streaming-model"));
        when(repository.findProvider("minutes")).thenReturn(java.util.Map.of(
                "apiKey", "saved-minutes", "endpoint", "https://minutes.example.test/chat", "model", "summary-model"));
        when(repository.findProvider("service-plan")).thenReturn(java.util.Map.of("plan", "BAILIAN"));
        when(repository.hasRunningMeeting()).thenReturn(false);
        var defaults = new AiProviderSettingsProperties();
        defaults.setAsrEnabled(true);
        defaults.setMinutesEnabled(true);
        var service = new AiProviderSettingsService(repository, defaults);

        var asr = service.getInternalAsrConfig();
        var minutes = service.getEffectiveMinutes(true, "deployment-key", "https://deployment.example.test/chat", "deployment-model");

        org.junit.jupiter.api.Assertions.assertEquals("saved-asr", asr.apiKey());
        org.junit.jupiter.api.Assertions.assertEquals("workspace-9", asr.workspaceId());
        org.junit.jupiter.api.Assertions.assertEquals("streaming-model", asr.model());
        org.junit.jupiter.api.Assertions.assertEquals("saved-minutes", minutes.apiKey());
        org.junit.jupiter.api.Assertions.assertEquals("https://minutes.example.test/chat", minutes.endpoint());
        org.junit.jupiter.api.Assertions.assertEquals("summary-model", minutes.model());
    }

    @Test
    void internalAsrUsesMeetingManagementUrlWithoutReturningToken() {
        var repository = mock(AiProviderSettingsRepository.class);
        when(repository.findProvider("service-plan")).thenReturn(java.util.Map.of(
                "plan", "MEETING_MANAGEMENT", "asrWebSocketUrl", "wss://asr.example.test/v1/asr/stream/direct",
                "summaryUrl", "http://ai.example.test/v1/ai/summary", "minutesUrl", "http://ai.example.test/v1/ai/minutes"));
        var defaults = new AiProviderSettingsProperties();
        defaults.setAsrEnabled(true);
        var config = new AiProviderSettingsService(repository, defaults).getInternalAsrConfig();
        org.junit.jupiter.api.Assertions.assertEquals("MEETING_MANAGEMENT", config.servicePlan());
        org.junit.jupiter.api.Assertions.assertEquals("wss://asr.example.test/v1/asr/stream/direct", config.asrWebSocketUrl());
        org.junit.jupiter.api.Assertions.assertNull(config.apiKey());
    }
}
