package com.jitsimeet.api.admin.dto;

public record InternalAsrConfig(boolean enabled, String apiKey, String workspaceId, String model) { }
