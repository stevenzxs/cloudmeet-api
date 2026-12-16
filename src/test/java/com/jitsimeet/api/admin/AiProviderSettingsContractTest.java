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
                .andExpect(jsonPath("$.minutesApiKey").doesNotExist());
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
}
