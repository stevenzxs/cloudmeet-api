package com.jitsimeet.api.transcript;

import org.junit.jupiter.api.Test;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import static org.junit.jupiter.api.Assertions.*;

class DeepSeekMinutesClientTest {
    @Test
    void disabledOrMissingKeyNeverAllowsProviderCall() {
        var disabled = new DeepSeekMinutesClient(false, "", "https://api.deepseek.com/chat/completions", "deepseek-chat");
        assertFalse(disabled.isAvailable());
        assertThrows(IllegalStateException.class, () -> disabled.summarize("transcript", "existing minutes"));

        var missingKey = new DeepSeekMinutesClient(true, " ", "https://api.deepseek.com/chat/completions", "deepseek-chat");
        assertFalse(missingKey.isAvailable());
    }

    @Test
    void refusesNonHttpsProviderEndpoints() {
        var client = new DeepSeekMinutesClient(true, "configured-key", "http://example.invalid/chat", "model");
        assertFalse(client.isAvailable());
    }

    @Test
    void sendsAuthenticatedJsonRequestAndReturnsValidatedStructuredMinutes() throws Exception {
        HttpClient http = mock(HttpClient.class);
        @SuppressWarnings("unchecked") HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn("{\"choices\":[{\"message\":{\"content\":\"{\\\"summary\\\":\\\"Decision recorded\\\",\\\"todos\\\":[]}\"}}]}");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);

        var client = new DeepSeekMinutesClient(true, "test-secret", "https://api.deepseek.com/chat/completions", "deepseek-chat", http);
        var result = new com.fasterxml.jackson.databind.ObjectMapper().readTree(client.summarize("Discussed a decision", ""));
        assertEquals("Decision recorded", result.path("summary").asText());
        assertTrue(result.path("todos").isArray());
    }

    @Test
    void mapsHttpFailureToSafeCodeWithoutExposingProviderBody() throws Exception {
        HttpClient http = mock(HttpClient.class);
        @SuppressWarnings("unchecked") HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(429);
        when(response.body()).thenReturn("private provider error details");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);

        var client = new DeepSeekMinutesClient(true, "test-secret", "https://api.deepseek.com/chat/completions", "deepseek-chat", http);
        var error = assertThrows(DeepSeekMinutesClient.ProviderException.class,
                () -> client.summarize("private transcript", ""));
        assertEquals("HTTP_429", error.code());
        assertFalse(error.getMessage().contains("private"));
    }

    @Test
    void rejectsMalformedStructuredMinutesWithSafeCode() throws Exception {
        HttpClient http = mock(HttpClient.class);
        @SuppressWarnings("unchecked") HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn("{\"choices\":[{\"message\":{\"content\":\"not-json\"}}]}");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);

        var client = new DeepSeekMinutesClient(true, "test-secret", "https://api.deepseek.com/chat/completions", "deepseek-chat", http);
        var error = assertThrows(DeepSeekMinutesClient.ProviderException.class,
                () -> client.summarize("private transcript", ""));
        assertEquals("PROVIDER_ERROR", error.code());
        assertFalse(error.getMessage().contains("private transcript"));
    }
}
