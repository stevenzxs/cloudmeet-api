package com.jitsimeet.api.transcript;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jitsimeet.api.admin.AiProviderSettingsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public final class IndependentAiClient implements MinutesProvider {
    private static final int MAX_INPUT_CHARS = 120_000;
    private final URI summaryEndpoint;
    private final URI minutesEndpoint;
    private final HttpClient http;
    private final ObjectMapper json = new ObjectMapper();
    private static final ThreadLocal<String> meetingIdContext = new ThreadLocal<>();
    private final java.util.function.Supplier<AiProviderSettingsService.EffectiveServicePlan> planSettings;

    @Autowired
    public IndependentAiClient(@Value("${app.transcript.minutes.independent-summary-url:}") String summaryUrl,
                               @Value("${app.transcript.minutes.independent-minutes-url:}") String minutesUrl,
                               @Value("${app.transcript.minutes.independent-timeout-seconds:45}") int timeoutSeconds,
                               AiProviderSettingsService settings) {
        this(summaryUrl, minutesUrl, timeoutSeconds,
                (java.util.function.Supplier<AiProviderSettingsService.EffectiveServicePlan>) settings::getEffectiveServicePlan);
    }

    public IndependentAiClient(String summaryUrl, String minutesUrl, int timeoutSeconds) {
        this(summaryUrl, minutesUrl, timeoutSeconds,
                (java.util.function.Supplier<AiProviderSettingsService.EffectiveServicePlan>) null);
    }

    IndependentAiClient(String summaryUrl, String minutesUrl, int timeoutSeconds,
                        java.util.function.Supplier<AiProviderSettingsService.EffectiveServicePlan> planSettings) {
        this.summaryEndpoint = endpoint(summaryUrl, "summary");
        this.minutesEndpoint = endpoint(minutesUrl, "minutes");
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(Math.max(1, timeoutSeconds))).build();
        this.planSettings = planSettings;
    }

    @Override public boolean isAvailable() { return summaryUri() != null && minutesUri() != null; }
    @Override public String summarize(String transcript, String currentMinutes) {
        if (transcript == null || transcript.isBlank()) throw new IllegalArgumentException("Transcript delta is required");
        long meetingId = requireNumericId(meetingIdContext.get());
        Map<String, Object> body = Map.of("text", transcript, "meetingId", meetingId, "windowIndex", 1,
                "contextSummary", currentMinutes == null ? "" : currentMinutes, "promptVersion", "v1");
        JsonNode response = post(summaryUri(), body);
        String summary = response.path("summary").asText("").trim();
        if (!success(response) || summary.isEmpty()) throw new ProviderException("INVALID_RESPONSE");
        return summary;
    }

    @Override public FinalMinutes generateFinal(String transcript, String meetingId) {
        if (transcript == null || transcript.isBlank()) throw new ProviderException("EMPTY_TRANSCRIPT");
        if (transcript.length() > MAX_INPUT_CHARS) throw new ProviderException("INPUT_TOO_LARGE");
        long numericId = requireNumericId(meetingId);
        JsonNode response = post(minutesUri(), Map.of("text", transcript, "meetingId", numericId,
                "products", List.of("todos"), "promptVersion", "v1"));
        if (!success(response)) throw new ProviderException("PROVIDER_REJECTED");
        JsonNode data = response.path("minutes").isObject() ? response : response.has("data") ? response.path("data") : response;
        String title = data.path("title").asText("").trim();
        String summary = data.path("summary").asText("").trim();
        List<String> decisions = strings(data.path("decisions"));
        List<String> risks = strings(data.path("risks"));
        if (data.path("minutes").isObject()) {
            JsonNode minutes = data.path("minutes");
            if (title.isEmpty()) title = minutes.path("title").asText("").trim();
            if (summary.isEmpty()) summary = minutes.path("summary").asText("").trim();
            decisions = lines(minutes.path("decisions").asText(""));
            risks = lines(minutes.path("risks").asText(""));
        }
        List<FinalMinutes.Todo> todos = new ArrayList<>();
        JsonNode todoArray = data.path("todos");
        if (!todoArray.isArray()) todoArray = response.path("todos");
        if (!todoArray.isArray() && response.path("data").isArray()) {
            todoArray = response.path("data");
            if (summary.isEmpty()) summary = response.path("summary").asText("").trim();
        }
        if (todoArray.isArray()) for (JsonNode item : todoArray) {
            if (item.isTextual()) todos.add(new FinalMinutes.Todo(item.asText(), null, null, null));
            else todos.add(new FinalMinutes.Todo(item.path("text").asText(item.path("content").asText("")), nullable(item, "owner"),
                    nullable(item, "dueDate") == null ? nullable(item, "due") : nullable(item, "dueDate"), nullable(item, "priority")));
        }
        if (summary.isEmpty()) throw new ProviderException("INVALID_RESPONSE");
        return new FinalMinutes(title, summary, decisions, risks, todos);
    }

    @Override public void setMeetingId(String meetingId) { if (meetingId == null) meetingIdContext.remove(); else meetingIdContext.set(meetingId); }
    public static void setCurrentMeetingId(String meetingId) { if (meetingId == null) meetingIdContext.remove(); else meetingIdContext.set(meetingId); }
    public static long requireNumericId(String value) {
        try { long id = Long.parseLong(value); if (id > 0) return id; }
        catch (Exception ignored) { }
        throw new ProviderException("INVALID_MEETING_ID");
    }

    private JsonNode post(URI uri, Object body) {
        if (uri == null) throw new ProviderException("NOT_CONFIGURED");
        try {
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(45))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
            HttpResponse<String> result = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (result.statusCode() < 200 || result.statusCode() >= 300) throw new ProviderException("HTTP_" + result.statusCode());
            return json.readTree(result.body());
        } catch (ProviderException error) { throw error; }
        catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new ProviderException("INTERRUPTED"); }
        catch (Exception error) { throw new ProviderException("PROVIDER_ERROR"); }
    }
    private URI summaryUri() {
        URI dynamic = planSettings == null ? null : endpoint(planSettings.get().summaryUrl(), "summary");
        return dynamic != null ? dynamic : summaryEndpoint;
    }
    private URI minutesUri() {
        URI dynamic = planSettings == null ? null : endpoint(planSettings.get().minutesUrl(), "minutes");
        return dynamic != null ? dynamic : minutesEndpoint;
    }
    private static boolean success(JsonNode node) { return node.path("code").asInt(-1) == 0; }
    private static String nullable(JsonNode node, String field) { return node.hasNonNull(field) ? node.path(field).asText() : null; }
    private static List<String> strings(JsonNode array) { List<String> out = new ArrayList<>(); if (array.isArray()) for (JsonNode n : array) if (!n.asText().isBlank()) out.add(n.asText()); return out; }
    private static List<String> lines(String text) { return text == null || text.isBlank() ? List.of() : java.util.Arrays.stream(text.split("\\R")).map(String::trim).filter(s -> !s.isEmpty()).toList(); }
    private static URI endpoint(String value, String path) {
        if (value == null || value.isBlank()) return null;
        try { URI uri = URI.create(value); if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())) return null;
            if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null || !uri.getPath().endsWith("/v1/ai/" + path)) return null; return uri;
        } catch (Exception error) { return null; }
    }
    public static final class ProviderException extends RuntimeException {
        private final String code; ProviderException(String code) { super(code); this.code = code; } public String code() { return code; }
    }
}
