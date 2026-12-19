package com.jitsimeet.api.transcript;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BailianMinutesClientTest {
    @Test
    void providerIsDisabledWithoutKeyAndRejectsNonHttpsEndpoint() {
        assertFalse(new BailianMinutesClient(true, "", "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions", "qwen3.7-flash").isAvailable());
        assertFalse(new BailianMinutesClient(true, "secret", "http://example.invalid/chat", "qwen3.7-flash").isAvailable());
        assertFalse(new BailianMinutesClient(false, "secret", "https://example.invalid/chat", "qwen3.7-flash").isAvailable());
    }

    @Test
    void sendsQwenJsonRequestAndReturnsValidatedMinutes() throws Exception {
        HttpClient http = mock(HttpClient.class);
        @SuppressWarnings("unchecked") HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn("{\"choices\":[{\"message\":{\"content\":\"{\\\"summary\\\":\\\"Decision recorded\\\",\\\"todos\\\":[]}\"}}]}");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);

        var client = new BailianMinutesClient(true, "test-secret", "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions", "qwen3.7-flash", http);
        var result = new ObjectMapper().readTree(client.summarize("Discussed a decision", ""));
        assertEquals("Decision recorded", result.path("summary").asText());
        assertTrue(result.path("todos").isArray());
    }

    @Test
    void providerFailuresExposeOnlySafeErrorCodes() throws Exception {
        HttpClient http = mock(HttpClient.class);
        @SuppressWarnings("unchecked") HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(503);
        when(response.body()).thenReturn("private transcript and provider details");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);
        var client = new BailianMinutesClient(true, "test-secret", "https://example.invalid/chat", "qwen3.7-flash", http);

        var error = assertThrows(BailianMinutesClient.ProviderException.class, () -> client.summarize("private transcript", ""));
        assertEquals("HTTP_503", error.code());
        assertFalse(error.getMessage().contains("private"));
    }

    @Test
    void rejectsJsonWithoutRequiredTodosArray() throws Exception {
        HttpClient http = mock(HttpClient.class);
        @SuppressWarnings("unchecked") HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn("{\"choices\":[{\"message\":{\"content\":\"{\\\"summary\\\":\\\"Summary only\\\"}\"}}]}");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);
        var client = new BailianMinutesClient(true, "test-secret", "https://example.invalid/chat", "qwen3.7-flash", http);

        var error = assertThrows(BailianMinutesClient.ProviderException.class, () -> client.summarize("delta", ""));
        assertEquals("INVALID_RESPONSE", error.code());
    }

    @Test
    void disablesThinkingByDefaultAndMapsTimeoutToSafeCode() throws Exception {
        HttpClient http = mock(HttpClient.class);
        @SuppressWarnings("unchecked") HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn("{\"choices\":[{\"message\":{\"content\":\"{\\\"summary\\\":\\\"Ok\\\",\\\"todos\\\":[]}\"}}]}");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);

        var client = new BailianMinutesClient(() -> new com.jitsimeet.api.admin.AiProviderSettingsService.EffectiveMinutes(
                true, "test-secret", "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions", "qwen3.7-flash", "test"),
                http, java.time.Duration.ofSeconds(120), false);
        client.summarize("transcript", "");
        var captor = org.mockito.ArgumentCaptor.forClass(HttpRequest.class);
        org.mockito.Mockito.verify(http).send(captor.capture(), any(HttpResponse.BodyHandler.class));
        var chunks = new java.util.ArrayList<byte[]>();
        captor.getValue().bodyPublisher().orElseThrow().subscribe(new java.util.concurrent.Flow.Subscriber<>() {
            @Override public void onSubscribe(java.util.concurrent.Flow.Subscription subscription) { subscription.request(Long.MAX_VALUE); }
            @Override public void onNext(java.nio.ByteBuffer item) {
                byte[] bytes = new byte[item.remaining()];
                item.get(bytes);
                chunks.add(bytes);
            }
            @Override public void onError(Throwable throwable) { }
            @Override public void onComplete() { }
        });
        String body = chunks.stream().map(bytes -> new String(bytes, java.nio.charset.StandardCharsets.UTF_8))
                .collect(java.util.stream.Collectors.joining());
        assertTrue(body.contains("\"enable_thinking\":false"), body);
        assertEquals(java.time.Duration.ofSeconds(120), captor.getValue().timeout().orElseThrow());

        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new java.net.http.HttpTimeoutException("request timed out"));
        var error = assertThrows(BailianMinutesClient.ProviderException.class,
                () -> client.generateFinal("transcript", "123"));
        assertEquals("HTTP_TIMEOUT", error.code());
    }

    @Test
    void generatesFinalMinutesAndMapsStructuredFields() throws Exception {
        HttpClient http = mock(HttpClient.class);
        @SuppressWarnings("unchecked") HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn("{\"choices\":[{\"message\":{\"content\":\"{\\\"title\\\":\\\"Launch\\\",\\\"summary\\\":\\\"Agreed\\\",\\\"decisions\\\":[\\\"Ship\\\"],\\\"risks\\\":[\\\"Delay\\\"],\\\"todos\\\":[{\\\"text\\\":\\\"Notify\\\",\\\"owner\\\":\\\"Lin\\\",\\\"dueDate\\\":\\\"Friday\\\",\\\"priority\\\":\\\"high\\\"}]}\"}}]}");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);

        var client = new BailianMinutesClient(true, "test-secret", "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions", "qwen3.7-flash", http);
        FinalMinutes result = client.generateFinal("Meeting transcript", "123");
        assertEquals("Launch", result.title());
        assertEquals("Agreed", result.summary());
        assertEquals(java.util.List.of("Ship"), result.decisions());
        assertEquals(java.util.List.of("Delay"), result.risks());
        assertEquals("Lin", result.todos().get(0).owner());
    }

    @Test
    void rejectsFinalMinutesWithoutSummary() throws Exception {
        HttpClient http = mock(HttpClient.class);
        @SuppressWarnings("unchecked") HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn("{\"choices\":[{\"message\":{\"content\":\"{\\\"title\\\":\\\"Title only\\\"}\"}}]}");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);
        var client = new BailianMinutesClient(true, "test-secret", "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions", "qwen3.7-flash", http);
        var error = assertThrows(BailianMinutesClient.ProviderException.class, () -> client.generateFinal("transcript", "123"));
        assertEquals("INVALID_RESPONSE", error.code());
    }
}
