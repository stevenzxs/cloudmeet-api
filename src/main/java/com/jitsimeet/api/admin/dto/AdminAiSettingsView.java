package com.jitsimeet.api.admin.dto;

public record AdminAiSettingsView(ProviderView asr, ProviderView minutes, ServicePlanView servicePlan) {
    public record ProviderView(boolean enabled, String source, String workspaceId, String endpoint,
                               String model, boolean secretConfigured) { }
    public record ServicePlanView(String plan, String source, String asrWebSocketUrl,
                                  String summaryUrl, String minutesUrl,
                                  boolean configured) { }
}
