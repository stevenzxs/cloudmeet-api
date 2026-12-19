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
    private final Duration requestTimeout;
    private final boolean enableThinking;

    public BailianMinutesClient(boolean enabled, String apiKey, String endpoint, String model) {
        this(enabled, apiKey, endpoint, model,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
    }

    public BailianMinutesClient(java.util.function.Supplier<com.jitsimeet.api.admin.AiProviderSettingsService.EffectiveMinutes> settings) {
        this(settings, Duration.ofSeconds(120), false);
    }

    public BailianMinutesClient(java.util.function.Supplier<com.jitsimeet.api.admin.AiProviderSettingsService.EffectiveMinutes> settings,
                                Duration requestTimeout, boolean enableThinking) {
        this(settings, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(), requestTimeout, enableThinking);
    }

    BailianMinutesClient(java.util.function.Supplier<com.jitsimeet.api.admin.AiProviderSettingsService.EffectiveMinutes> settings,
                         HttpClient http, Duration requestTimeout, boolean enableThinking) {
        this.enabled = false; this.apiKey = ""; this.endpoint = URI.create("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions");
        this.model = ""; this.http = http; this.effectiveSettings = settings;
        this.requestTimeout = requestTimeout;
        this.enableThinking = enableThinking;
    }

    BailianMinutesClient(boolean enabled, String apiKey, String endpoint, String model, HttpClient http) {
        this.enabled = enabled;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.endpoint = URI.create(endpoint == null || endpoint.isBlank()
                ? "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions" : endpoint);
        this.model = model == null || model.isBlank() ? "qwen3.7-flash" : model;
        this.http = http;
        this.effectiveSettings = null;
        this.requestTimeout = Duration.ofSeconds(120);
        this.enableThinking = false;
    }

    private String requestBody(String model, String systemPrompt, String userPrompt) throws Exception {
        var payload = new java.util.HashMap<String, Object>(Map.of("model", model, "temperature", 0.2,
                "response_format", Map.of("type", "json_object"), "messages", new Object[]{
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userPrompt)}));
        if (!enableThinking) payload.put("enable_thinking", false);
        return json.writeValueAsString(payload);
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
            String body = requestBody(selectedModel, "你是严谨的会议纪要助手。仅依据提供的材料。", instructions);
            HttpRequest request = HttpRequest.newBuilder(selectedEndpoint).timeout(requestTimeout)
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
        } catch (java.net.http.HttpTimeoutException error) {
            throw new ProviderException("HTTP_TIMEOUT");
        } catch (Exception error) {
            org.slf4j.LoggerFactory.getLogger(BailianMinutesClient.class)
                    .warn("Bailian summary request failed ({})", error.getClass().getSimpleName());
            throw new ProviderException("PROVIDER_ERROR");
        }
    }

    @Override public FinalMinutes generateFinal(String transcript, String meetingId) {
        var current = effectiveSettings == null ? null : effectiveSettings.get();
        boolean active = current == null ? isAvailable()
                : current.enabled() && !current.apiKey().isBlank() && isHttps(current.endpoint()) && !current.model().isBlank();
        if (!active) throw new ProviderException("NOT_CONFIGURED");
        if (transcript == null || transcript.isBlank()) throw new ProviderException("EMPTY_TRANSCRIPT");
        if (transcript.length() > 120_000) throw new ProviderException("INPUT_TOO_LARGE");
        try {
            String prompt = "根据完整会议转写生成结构化会议纪要。只依据转写，不得推断。输出 JSON 对象："
                    + "title（标题字符串）、summary（总结字符串）、decisions（字符串数组）、risks（字符串数组）、todos（对象数组，字段 text、owner、dueDate、priority）。\n"
                    + transcript;
            String selectedModel = current == null ? model : current.model();
            String selectedKey = current == null ? apiKey : current.apiKey();
            URI selectedEndpoint = current == null ? endpoint : URI.create(current.endpoint());
            String body = requestBody(selectedModel, "你是严谨的会议纪要助手。仅依据提供的转写内容。", prompt);
            HttpRequest request = HttpRequest.newBuilder(selectedEndpoint).timeout(requestTimeout)
                    .header("Authorization", "Bearer " + selectedKey).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300)
                throw new ProviderException("HTTP_" + response.statusCode());
            JsonNode envelope = json.readTree(response.body());
            String content = envelope.path("choices").path(0).path("message").path("content").asText("");
            JsonNode result = json.readTree(content);
            String summary = result.path("summary").asText("").trim();
            if (summary.isEmpty() || !result.path("todos").isArray()) throw new ProviderException("INVALID_RESPONSE");
            return new FinalMinutes(result.path("title").asText("").trim(), summary,
                    strings(result.path("decisions")), strings(result.path("risks")), todos(result.path("todos")));
        } catch (ProviderException error) {
            throw error;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new ProviderException("INTERRUPTED");
        } catch (java.net.http.HttpTimeoutException error) {
            throw new ProviderException("HTTP_TIMEOUT");
        } catch (Exception error) {
            org.slf4j.LoggerFactory.getLogger(BailianMinutesClient.class)
                    .warn("Bailian final minutes request failed ({})", error.getClass().getSimpleName());
            throw new ProviderException("PROVIDER_ERROR");
        }
    }

    private static java.util.List<String> strings(JsonNode values) {
        if (!values.isArray()) return java.util.List.of();
        java.util.List<String> result = new java.util.ArrayList<>();
        for (JsonNode value : values) if (value.isTextual() && !value.asText().isBlank()) result.add(value.asText().trim());
        return java.util.List.copyOf(result);
    }

    private static java.util.List<FinalMinutes.Todo> todos(JsonNode values) {
        java.util.List<FinalMinutes.Todo> result = new java.util.ArrayList<>();
        for (JsonNode item : values) {
            String text = item.isTextual() ? item.asText().trim() : item.path("text").asText(item.path("content").asText("")).trim();
            if (!text.isEmpty()) result.add(new FinalMinutes.Todo(text, nullable(item, "owner"), nullable(item, "dueDate"), nullable(item, "priority")));
        }
        return java.util.List.copyOf(result);
    }

    private static String nullable(JsonNode node, String field) {
        return node.hasNonNull(field) && !node.path(field).asText().isBlank() ? node.path(field).asText().trim() : null;
    }

    private static String safe(String value) { return value == null ? "" : value; }
    private static boolean isHttps(String value) { try { URI u = URI.create(value); return "https".equalsIgnoreCase(u.getScheme()) && u.getHost() != null && u.getUserInfo() == null; } catch (Exception e) { return false; } }

    public static final class ProviderException extends RuntimeException {
        private final String code;
        ProviderException(String code) { super(code); this.code = code; }
        public String code() { return code; }
    }
}
