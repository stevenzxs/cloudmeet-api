package com.jitsimeet.api.admin.dto;

public record AdminAiSettingsView(ProviderView asr, ProviderView minutes) {
    public record ProviderView(boolean enabled, String source, String workspaceId, String endpoint,
                               String model, boolean secretConfigured) { }
}
