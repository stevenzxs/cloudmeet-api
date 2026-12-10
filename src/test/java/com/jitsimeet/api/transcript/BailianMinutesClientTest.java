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
}
