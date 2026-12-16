package com.jitsimeet.api.transcript;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

public final class BailianMinutesClient implements MinutesProvider {
    private final boolean enabled;
    private final String apiKey;
    private final URI endpoint;
    private final String model;
    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper();
    private final java.util.function.Supplier<com.jitsimeet.api.admin.AiProviderSettingsService.EffectiveMinutes> effectiveSettings;

    public BailianMinutesClient(boolean enabled, String apiKey, String endpoint, String model) {
        this(enabled, apiKey, endpoint, model,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
    }

    public BailianMinutesClient(java.util.function.Supplier<com.jitsimeet.api.admin.AiProviderSettingsService.EffectiveMinutes> settings) {
        this.enabled = false; this.apiKey = ""; this.endpoint = URI.create("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions");
        this.model = ""; this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(); this.effectiveSettings = settings;
    }

    BailianMinutesClient(boolean enabled, String apiKey, String endpoint, String model, HttpClient http) {
        this.enabled = enabled;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.endpoint = URI.create(endpoint == null || endpoint.isBlank()
                ? "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions" : endpoint);
        this.model = model == null || model.isBlank() ? "qwen3.7-flash" : model;
        this.http = http;
        this.effectiveSettings = null;
    }

    public boolean isAvailable() {
        if (effectiveSettings != null) {
            var s = effectiveSettings.get();
            return s.enabled() && !s.apiKey().isBlank() && isHttps(s.endpoint()) && !s.model().isBlank();
        }
        return enabled && !apiKey.isEmpty() && "https".equalsIgnoreCase(endpoint.getScheme())
                && endpoint.getHost() != null && !model.isBlank();
    }

    public String summarize(String transcript, String currentMinutes) {
        var current = effectiveSettings == null ? null : effectiveSettings.get();
        boolean active = current == null ? isAvailable() : current.enabled() && !current.apiKey().isBlank() && isHttps(current.endpoint()) && !current.model().isBlank();
        if (!active) throw new IllegalStateException("Bailian minutes provider is disabled or not configured");
        if (transcript == null || transcript.isBlank()) throw new IllegalArgumentException("Transcript delta is required");
        try {
            String instructions = "更新会议纪要，只根据输入内容总结。输出 JSON 对象，包含 summary（字符串）和 todos（数组）。"
                    + "责任人仅在转写明确提及时填写。不得推断。\n已有纪要：" + safe(currentMinutes)
                    + "\n新增转写：" + transcript;
            String selectedModel = current == null ? model : current.model();
            String selectedKey = current == null ? apiKey : current.apiKey();
            URI selectedEndpoint = current == null ? endpoint : URI.create(current.endpoint());
            String body = json.writeValueAsString(Map.of("model", selectedModel, "temperature", 0.2,
                    "response_format", Map.of("type", "json_object"), "messages", new Object[]{
                            Map.of("role", "system", "content", "你是严谨的会议纪要助手。仅依据提供的材料。"),
                            Map.of("role", "user", "content", instructions)}));
            HttpRequest request = HttpRequest.newBuilder(selectedEndpoint).timeout(Duration.ofSeconds(30))
                    .header("Authorization", "Bearer " + selectedKey).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300)
                throw new ProviderException("HTTP_" + response.statusCode());
            JsonNode envelope = json.readTree(response.body());
            String content = envelope.path("choices").path(0).path("message").path("content").asText("");
            JsonNode structured = json.readTree(content);
            String summary = structured.path("summary").asText("").trim();
            JsonNode todos = structured.path("todos");
            if (summary.isEmpty() || summary.length() > 100_000 || !todos.isArray())
                throw new ProviderException("INVALID_RESPONSE");
            return json.writeValueAsString(Map.of("summary", summary, "todos", todos));
        } catch (ProviderException error) {
            throw error;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new ProviderException("INTERRUPTED");
        } catch (Exception error) {
            throw new ProviderException("PROVIDER_ERROR");
        }
    }

    @Override public FinalMinutes generateFinal(String transcript, String meetingId) {
        throw new IllegalStateException("Final minutes generation is not supported by the Bailian incremental provider");
    }

    private static String safe(String value) { return value == null ? "" : value; }
    private static boolean isHttps(String value) { try { URI u = URI.create(value); return "https".equalsIgnoreCase(u.getScheme()) && u.getHost() != null && u.getUserInfo() == null; } catch (Exception e) { return false; } }

    public static final class ProviderException extends RuntimeException {
        private final String code;
        ProviderException(String code) { super(code); this.code = code; }
        public String code() { return code; }
    }
}
