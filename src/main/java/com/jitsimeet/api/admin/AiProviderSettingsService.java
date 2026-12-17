package com.jitsimeet.api.admin;

import com.jitsimeet.api.admin.dto.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.context.SecurityContextHolder;
import com.jitsimeet.api.auth.dto.UserProfileResponse;

@Service
public class AiProviderSettingsService {
    private final AiProviderSettingsRepository repository;
    private final AiProviderSettingsProperties defaults;

    public AiProviderSettingsService(AiProviderSettingsRepository repository, AiProviderSettingsProperties defaults) {
        this.repository = repository;
        this.defaults = defaults;
    }

    public record EffectiveMinutes(boolean enabled, String apiKey, String endpoint, String model, String source) { }
    public record EffectiveServicePlan(String plan, String asrWebSocketUrl, String summaryUrl, String minutesUrl, String source) { }

    private Map<String, String> values(String provider) {
        return new java.util.HashMap<>(repository.findProvider(provider));
    }

    public AdminAiSettingsView getAdminView() {
        Map<String, String> asr = values("asr");
        Map<String, String> minutes = values("minutes");
        Map<String, String> servicePlan = values("service-plan");
        String plan = value(servicePlan, "plan", defaults.getServicePlan());
        return new AdminAiSettingsView(
                new AdminAiSettingsView.ProviderView(defaults.isAsrEnabled() && !value(asr, "apiKey", defaults.getAsrApiKey()).isBlank()
                                && !value(asr, "workspaceId", defaults.getAsrWorkspaceId()).isBlank(), source(asr),
                        value(asr, "workspaceId", defaults.getAsrWorkspaceId()), null,
                        value(asr, "model", defaults.getAsrModel()), configured(asr, "apiKey", defaults.getAsrApiKey())),
                new AdminAiSettingsView.ProviderView(defaults.isMinutesEnabled() && !value(minutes, "apiKey", defaults.getMinutesApiKey()).isBlank(), source(minutes), null,
                        value(minutes, "endpoint", defaults.getMinutesEndpoint()),
                        value(minutes, "model", defaults.getMinutesModel()), configured(minutes, "apiKey", defaults.getMinutesApiKey())),
                new AdminAiSettingsView.ServicePlanView(plan, source(servicePlan),
                        value(servicePlan, "asrWebSocketUrl", defaults.getMeetingManagementAsrWebSocketUrl()),
                        value(servicePlan, "summaryUrl", defaults.getMeetingManagementSummaryUrl()),
                        value(servicePlan, "minutesUrl", defaults.getMeetingManagementMinutesUrl()),
                        servicePlanConfigured(plan, servicePlan, defaults)));
    }

    public EffectiveServicePlan getEffectiveServicePlan() {
        Map<String, String> values = values("service-plan");
        String plan = value(values, "plan", defaults.getServicePlan());
        String summaryUrl = value(values, "summaryUrl", defaults.getMeetingManagementSummaryUrl());
        String minutesUrl = value(values, "minutesUrl", defaults.getMeetingManagementMinutesUrl());
        if (!values.containsKey("summaryUrl") && !defaults.getMeetingManagementSummaryUrl().equals(summaryUrl)) summaryUrl = defaults.getMeetingManagementSummaryUrl();
        return new EffectiveServicePlan(plan,
                value(values, "asrWebSocketUrl", defaults.getMeetingManagementAsrWebSocketUrl()),
                summaryUrl, minutesUrl, source(values));
    }

    @Transactional
    public void saveServicePlanOverride(ServicePlanSettingsUpdate request) {
        ensureNoRunningMeeting();
        if (request == null || request.plan() == null) throw bad();
        String plan = request.plan().trim().toUpperCase(java.util.Locale.ROOT);
        if (!plan.equals("BAILIAN") && !plan.equals("MEETING_MANAGEMENT")) throw bad();
        Map<String, String> current = values("service-plan");
        String asrUrl = preserveNull(request.asrWebSocketUrl(), current, "asrWebSocketUrl", defaults.getMeetingManagementAsrWebSocketUrl());
        String summaryUrl = preserveNull(request.summaryUrl(), current, "summaryUrl", defaults.getMeetingManagementSummaryUrl());
        String minutesUrl = preserveNull(request.minutesUrl(), current, "minutesUrl", defaults.getMeetingManagementMinutesUrl());
        if (!plan.equals("BAILIAN") && (!validWebSocket(asrUrl) || !validHttp(summaryUrl) || !validHttp(minutesUrl))) throw bad();
        UUID actor = actorId();
        saveChanged("service-plan", current, "asrWebSocketUrl", asrUrl, actor);
        saveChanged("service-plan", current, "summaryUrl", summaryUrl, actor);
        saveChanged("service-plan", current, "minutesUrl", minutesUrl, actor);
        saveChanged("service-plan", current, "plan", plan, actor);
    }

    @Transactional
    public void clearServicePlanOverride() { ensureNoRunningMeeting(); repository.clear("service-plan", actorId()); }

    @Transactional
    public void saveUnifiedSettings(UnifiedAiSettingsUpdate request) {
        ensureNoRunningMeeting();
        if (request == null || request.plan() == null) throw bad();

        String plan = request.plan().trim().toUpperCase(java.util.Locale.ROOT);
        if (!plan.equals("BAILIAN") && !plan.equals("MEETING_MANAGEMENT")) throw bad();

        Map<String, String> asr = values("asr");
        Map<String, String> minutes = values("minutes");
        Map<String, String> servicePlan = values("service-plan");
        if (!servicePlan.containsKey("plan") && plan.equals(defaults.getServicePlan())) servicePlan.put("plan", "\u0000preserve");
        String asrKey = preserveBlank(request.asrApiKey(), asr, "apiKey", defaults.getAsrApiKey());
        String workspace = preserveNull(request.asrWorkspaceId(), asr, "workspaceId", defaults.getAsrWorkspaceId());
        String asrModel = preserveNull(request.asrModel(), asr, "model", defaults.getAsrModel());
        String minutesKey = preserveBlank(request.minutesApiKey(), minutes, "apiKey", defaults.getMinutesApiKey());
        String endpoint = preserveNull(request.minutesEndpoint(), minutes, "endpoint", defaults.getMinutesEndpoint());
        String minutesModel = preserveNull(request.minutesModel(), minutes, "model", defaults.getMinutesModel());
        String asrUrl = preserveNull(request.asrWebSocketUrl(), servicePlan, "asrWebSocketUrl", defaults.getMeetingManagementAsrWebSocketUrl());
        String summaryUrl = preserveNull(request.summaryUrl(), servicePlan, "summaryUrl", defaults.getMeetingManagementSummaryUrl());
        String minutesUrl = preserveNull(request.minutesUrl(), servicePlan, "minutesUrl", defaults.getMeetingManagementMinutesUrl());

        if ((request.asrApiKey() != null && !request.asrApiKey().isBlank() && blankOrTooLong(asrKey, 4096))
                || workspace == null || !workspace.matches("[A-Za-z0-9_-]{1,128}")
                || blankOrTooLong(asrModel, 128)
                || (request.minutesApiKey() != null && !request.minutesApiKey().isBlank() && blankOrTooLong(minutesKey, 4096))
                || !validHttps(endpoint) || blankOrTooLong(minutesModel, 128)
                || (plan.equals("MEETING_MANAGEMENT") && (!validWebSocket(asrUrl) || !validHttp(summaryUrl) || !validHttp(minutesUrl)))) {
            throw bad();
        }

        UUID actor = actorId();
        preserveSecretIfBlank(request.asrApiKey(), asr, "apiKey");
        preserveSecretIfBlank(request.minutesApiKey(), minutes, "apiKey");
        saveChanged("asr", asr, "apiKey", asrKey, actor);
        saveChanged("asr", asr, "workspaceId", workspace, actor);
        saveChanged("asr", asr, "model", asrModel, actor);
        saveChanged("minutes", minutes, "apiKey", minutesKey, actor);
        saveChanged("minutes", minutes, "endpoint", endpoint, actor);
        saveChanged("minutes", minutes, "model", minutesModel, actor);
        saveChanged("service-plan", servicePlan, "asrWebSocketUrl", asrUrl, actor);
        saveChanged("service-plan", servicePlan, "summaryUrl", summaryUrl, actor);
        saveChanged("service-plan", servicePlan, "minutesUrl", minutesUrl, actor);
        saveChanged("service-plan", servicePlan, "plan", plan, actor);
    }

    private static void preserveSecretIfBlank(String input, Map<String, String> current, String key) {
        if ((input == null || input.isBlank()) && current.containsKey(key)) current.put(key, "\u0000preserve");
    }

    private void ensureNoRunningMeeting() {
        repository.lockMeetingTableForSettingsChange();
        if (repository.hasRunningMeeting()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot change AI settings while a video meeting is running");
        }
    }

    public InternalAsrConfig getInternalAsrConfig() {
        Map<String, String> asr = values("asr");
        EffectiveServicePlan servicePlan = getEffectiveServicePlan();
        if ("MEETING_MANAGEMENT".equals(servicePlan.plan())) {
            String url = servicePlan.asrWebSocketUrl();
            boolean enabled = defaults.isAsrEnabled() && validWebSocket(url);
            return new InternalAsrConfig(enabled, null, null, null, servicePlan.plan(), url, defaults.getMeetingManagementAsrSampleRate());
        }
        String apiKey = value(asr, "apiKey", defaults.getAsrApiKey());
        String workspaceId = value(asr, "workspaceId", defaults.getAsrWorkspaceId());
        boolean enabled = (defaults.isAsrEnabled() || !asr.isEmpty())
                && !apiKey.isBlank() && !workspaceId.isBlank();
        return new InternalAsrConfig(enabled, apiKey, workspaceId, value(asr, "model", defaults.getAsrModel()), servicePlan.plan(), null, defaults.getMeetingManagementAsrSampleRate());
    }

    public EffectiveMinutes getEffectiveMinutes(boolean deploymentEnabled, String deploymentKey,
            String deploymentEndpoint, String deploymentModel) {
        Map<String, String> minutes = values("minutes");
        return new EffectiveMinutes(deploymentEnabled && defaults.isMinutesEnabled(),
                value(minutes, "apiKey", deploymentKey), value(minutes, "endpoint", deploymentEndpoint),
                value(minutes, "model", deploymentModel), source(minutes));
    }

    @Transactional
    public void saveAsrOverride(AsrSettingsUpdate request) {
        ensureNoRunningMeeting();
        if (request == null) throw bad();
        Map<String, String> current = values("asr");
        String key = preserveBlank(request.apiKey(), current, "apiKey", defaults.getAsrApiKey());
        String workspace = preserveNull(request.workspaceId(), current, "workspaceId", defaults.getAsrWorkspaceId());
        String model = preserveNull(request.model(), current, "model", defaults.getAsrModel());
        if (blankOrTooLong(key, 4096) || workspace == null || !workspace.matches("[A-Za-z0-9_-]{1,128}")
                || blankOrTooLong(model, 128)) throw bad();
        UUID actor = actorId();
        if ((request.apiKey() == null || request.apiKey().isBlank()) && current.containsKey("apiKey")) current.put("apiKey", "\u0000preserve");
        saveChanged("asr", current, "apiKey", key, actor);
        saveChanged("asr", current, "workspaceId", workspace, actor);
        saveChanged("asr", current, "model", model, actor);
    }

    @Transactional
    public void saveMinutesOverride(MinutesSettingsUpdate request) {
        ensureNoRunningMeeting();
        if (request == null) throw bad();
        Map<String, String> current = values("minutes");
        String key = preserveBlank(request.apiKey(), current, "apiKey", defaults.getMinutesApiKey());
        String endpoint = preserveNull(request.endpoint(), current, "endpoint", defaults.getMinutesEndpoint());
        String model = preserveNull(request.model(), current, "model", defaults.getMinutesModel());
        if (blankOrTooLong(key, 4096) || !validHttps(endpoint) || blankOrTooLong(model, 128)) throw bad();
        UUID actor = actorId();
        if ((request.apiKey() == null || request.apiKey().isBlank()) && current.containsKey("apiKey")) current.put("apiKey", "\u0000preserve");
        saveChanged("minutes", current, "apiKey", key, actor);
        saveChanged("minutes", current, "endpoint", endpoint, actor);
        saveChanged("minutes", current, "model", model, actor);
    }

    @Transactional
    public void clearAsrOverride() { ensureNoRunningMeeting(); repository.clear("asr", actorId()); }
    @Transactional
    public void clearMinutesOverride() { ensureNoRunningMeeting(); repository.clear("minutes", actorId()); }

    private void save(String provider, String key, String value, UUID actor) {
        repository.upsert(provider, key, value, actor);
    }
    private void saveChanged(String provider, Map<String, String> current, String key, String value, UUID actor) {
        if ("\u0000preserve".equals(current.get(key))) return;
        String fallback = provider.equals("service-plan") ? switch (key) {
            case "plan" -> defaults.getServicePlan();
            case "asrWebSocketUrl" -> defaults.getMeetingManagementAsrWebSocketUrl();
            case "summaryUrl" -> defaults.getMeetingManagementSummaryUrl();
            default -> defaults.getMeetingManagementMinutesUrl();
        } : provider.equals("asr") ? switch (key) {
            case "apiKey" -> defaults.getAsrApiKey(); case "workspaceId" -> defaults.getAsrWorkspaceId(); default -> defaults.getAsrModel();
        } : switch (key) {
            case "apiKey" -> defaults.getMinutesApiKey(); case "endpoint" -> defaults.getMinutesEndpoint(); default -> defaults.getMinutesModel();
        };
        if (!value.equals(fallback) || current.containsKey(key)) save(provider, key, value, actor);
    }
    private static UUID actorId() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof UserProfileResponse profile ? profile.id() : null;
    }
    private static String preserveBlank(String input, Map<String, String> old, String key, String fallback) {
        return input == null || input.isBlank() ? value(old, key, fallback) : input.trim();
    }
    private static String preserveNull(String input, Map<String, String> old, String key, String fallback) {
        return input == null ? value(old, key, fallback) : input.trim();
    }
    private static String value(Map<String, String> values, String key, String fallback) {
        return values.getOrDefault(key, fallback == null ? "" : fallback);
    }
    private static boolean configured(Map<String, String> values, String key, String fallback) {
        return !value(values, key, fallback).isBlank();
    }
    private static String source(Map<String, String> values) { return values.isEmpty() ? "compose" : "admin"; }
    private static boolean blankOrTooLong(String value, int max) { return value == null || value.isBlank() || value.length() > max; }
    private static boolean validHttps(String endpoint) {
        try {
            var uri = java.net.URI.create(endpoint);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (RuntimeException ignored) { return false; }
    }
    private static boolean validHttp(String endpoint) {
        if (endpoint == null || endpoint.isBlank() || endpoint.length() > 2048) return false;
        try {
            var uri = java.net.URI.create(endpoint);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getUserInfo() == null && uri.getFragment() == null;
        } catch (RuntimeException ignored) { return false; }
    }
    private static boolean validWebSocket(String endpoint) {
        if (endpoint == null || endpoint.isBlank() || endpoint.length() > 2048) return false;
        try {
            var uri = java.net.URI.create(endpoint);
            return ("ws".equalsIgnoreCase(uri.getScheme()) || "wss".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getUserInfo() == null && uri.getFragment() == null;
        } catch (RuntimeException ignored) { return false; }
    }
    private static boolean servicePlanConfigured(String plan, Map<String, String> values, AiProviderSettingsProperties defaults) {
        if ("BAILIAN".equals(plan)) return true;
        return validWebSocket(value(values, "asrWebSocketUrl", defaults.getMeetingManagementAsrWebSocketUrl()))
                && validHttp(value(values, "summaryUrl", defaults.getMeetingManagementSummaryUrl()))
                && validHttp(value(values, "minutesUrl", defaults.getMeetingManagementMinutesUrl()));
    }
    private static ResponseStatusException bad() { return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid AI provider settings"); }
}
