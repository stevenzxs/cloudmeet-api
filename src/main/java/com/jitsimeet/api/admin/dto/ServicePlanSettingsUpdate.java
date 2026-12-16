package com.jitsimeet.api.admin.dto;

public record ServicePlanSettingsUpdate(String plan, String asrWebSocketUrl,
                                        String summaryUrl, String minutesUrl) { }
