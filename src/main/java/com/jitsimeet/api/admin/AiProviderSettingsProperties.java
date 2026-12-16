package com.jitsimeet.api.admin;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.ai-settings")
public class AiProviderSettingsProperties {
    private boolean asrEnabled = false;
    private String asrApiKey = "";
    private String asrWorkspaceId = "";
    private String asrModel = "qwen-audio-3.0-asr-flash-streaming";
    private boolean minutesEnabled = false;
    private String minutesApiKey = "";
    private String minutesEndpoint = "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions";
    private String minutesModel = "qwen3.7-flash";
    private String servicePlan = "BAILIAN";
    private String meetingManagementAsrWebSocketUrl = "";
    private String meetingManagementSummaryUrl = "";
    private String meetingManagementMinutesUrl = "";
    private int meetingManagementAsrSampleRate = 16000;

    public boolean isAsrEnabled() { return asrEnabled; }
    public void setAsrEnabled(boolean value) { asrEnabled = value; }
    public String getAsrApiKey() { return asrApiKey; }
    public void setAsrApiKey(String value) { asrApiKey = value; }
    public String getAsrWorkspaceId() { return asrWorkspaceId; }
    public void setAsrWorkspaceId(String value) { asrWorkspaceId = value; }
    public String getAsrModel() { return asrModel; }
    public void setAsrModel(String value) { asrModel = value; }
    public boolean isMinutesEnabled() { return minutesEnabled; }
    public void setMinutesEnabled(boolean value) { minutesEnabled = value; }
    public String getMinutesApiKey() { return minutesApiKey; }
    public void setMinutesApiKey(String value) { minutesApiKey = value; }
    public String getMinutesEndpoint() { return minutesEndpoint; }
    public void setMinutesEndpoint(String value) { minutesEndpoint = value; }
    public String getMinutesModel() { return minutesModel; }
    public void setMinutesModel(String value) { minutesModel = value; }
    public String getServicePlan() { return servicePlan; }
    public void setServicePlan(String value) { servicePlan = value; }
    public String getMeetingManagementAsrWebSocketUrl() { return meetingManagementAsrWebSocketUrl; }
    public void setMeetingManagementAsrWebSocketUrl(String value) { meetingManagementAsrWebSocketUrl = value; }
    public String getMeetingManagementSummaryUrl() { return meetingManagementSummaryUrl; }
    public void setMeetingManagementSummaryUrl(String value) { meetingManagementSummaryUrl = value; }
    public String getMeetingManagementMinutesUrl() { return meetingManagementMinutesUrl; }
    public void setMeetingManagementMinutesUrl(String value) { meetingManagementMinutesUrl = value; }
    public int getMeetingManagementAsrSampleRate() { return meetingManagementAsrSampleRate; }
    public void setMeetingManagementAsrSampleRate(int value) { meetingManagementAsrSampleRate = value; }
}
