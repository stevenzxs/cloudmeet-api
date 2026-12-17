package com.jitsimeet.api.admin.dto;

public record UnifiedAiSettingsUpdate(String plan, String asrApiKey, String asrWorkspaceId, String asrModel,
                                      String minutesApiKey, String minutesEndpoint, String minutesModel,
                                      String asrWebSocketUrl, String summaryUrl, String minutesUrl) { }
