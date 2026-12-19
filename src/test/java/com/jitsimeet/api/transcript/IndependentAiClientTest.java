package com.jitsimeet.api.transcript;

import org.junit.jupiter.api.Test;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class IndependentAiClientTest {
    @Test void postsExactSummaryContractWithoutSessionCredentials() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        java.util.concurrent.atomic.AtomicReference<String> requestBody = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<String> authorization = new java.util.concurrent.atomic.AtomicReference<>();
        server.createContext("/v1/ai/summary", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] response = "{\"code\":0,\"summary\":\"摘要\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length); exchange.getResponseBody().write(response); exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            IndependentAiClient client = new IndependentAiClient(base + "/v1/ai/summary", base + "/v1/ai/minutes", 5);
            IndependentAiClient.setCurrentMeetingId("482416334");
            assertEquals("摘要", client.summarize("会议文本", "上次总结"));
            assertTrue(requestBody.get().contains("\"text\":\"会议文本\""));
            assertNull(authorization.get());
        } finally { IndependentAiClient.setCurrentMeetingId(null); server.stop(0); }
    }
    @Test void resolvesEndpointsFromEffectiveServicePlanWhenEnvUrlsAreBlank() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/ai/summary", exchange -> {
            byte[] response = "{\"code\":0,\"summary\":\"动态摘要\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length); exchange.getResponseBody().write(response); exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            var plan = new com.jitsimeet.api.admin.AiProviderSettingsService.EffectiveServicePlan(
                    "MEETING_MANAGEMENT", "", base + "/v1/ai/summary", base + "/v1/ai/minutes", "admin");
            IndependentAiClient client = new IndependentAiClient("", "", 5, () -> plan);
            assertTrue(client.isAvailable());
            IndependentAiClient.setCurrentMeetingId("575076104");
            assertEquals("动态摘要", client.summarize("新增转写", ""));
        } finally { IndependentAiClient.setCurrentMeetingId(null); server.stop(0); }
    }

    @Test void rejectsMissingEndpointsWithoutInventingCredentials() {
        IndependentAiClient client = new IndependentAiClient("", "", 5);
        assertFalse(client.isAvailable());
        assertThrows(IndependentAiClient.ProviderException.class, () -> client.summarize("text", ""));
    }
    @Test void rejectsEndpointsWithUnexpectedPath() {
        IndependentAiClient client = new IndependentAiClient("http://localhost/summary", "http://localhost/minutes", 5);
        assertFalse(client.isAvailable());
    }
    @Test void oversizedFinalTranscriptFailsExplicitly() {
        IndependentAiClient client = new IndependentAiClient("http://localhost/v1/ai/summary", "http://localhost/v1/ai/minutes", 5);
        assertThrows(IndependentAiClient.ProviderException.class,
                () -> client.generateFinal("x".repeat(120_001), "123"));
    }
}
