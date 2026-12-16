package com.jitsimeet.api.admin.dto;

public record InternalAsrConfig(boolean enabled, String apiKey, String workspaceId, String model,
                                String servicePlan, String asrWebSocketUrl, int sampleRate) {
    public InternalAsrConfig(boolean enabled, String apiKey, String workspaceId, String model) {
        this(enabled, apiKey, workspaceId, model, "BAILIAN", null, 16000);
    }
}
