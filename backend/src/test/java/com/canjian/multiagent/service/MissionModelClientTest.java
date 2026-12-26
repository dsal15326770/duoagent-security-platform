package com.canjian.multiagent.service;

import com.canjian.multiagent.model.LlmModelConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MissionModelClientTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test void sendsRealBoundedOllamaRequestAndParsesResponse() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/chat", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{\"message\":{\"content\":\"{\\\"reply\\\":\\\"规划逆向\\\",\\\"agentIds\\\":[2]}\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            ConfigManagementService configs = mock(ConfigManagementService.class);
            when(configs.validateSafeHttpUrl(anyString(), eq(true))).thenReturn(null);
            LlmModelConfig model = model("OLLAMA", "http://127.0.0.1:" + server.getAddress().getPort());
            var result = new MissionModelClient(json, configs).complete(model, "Only JSON", List.of(
                    new MissionModelClient.Message("USER", "分析目标")));
            assertEquals("RESPONDED", result.status());
            assertTrue(result.text().contains("agentIds"));
            JsonNode sent = json.readTree(requestBody.get());
            assertEquals("test-model", sent.path("model").asText());
            assertFalse(sent.path("stream").asBoolean(true));
            assertEquals("分析目标", sent.path("messages").path(1).path("content").asText());
        } finally { server.stop(0); }
    }

    @Test void unsupportedProviderDoesNotPretendToCallModel() {
        ConfigManagementService configs = mock(ConfigManagementService.class);
        var result = new MissionModelClient(json, configs).complete(model("UNKNOWN", "https://example.org/v1"),
                "system", List.of(new MissionModelClient.Message("USER", "hello")));
        assertEquals("UNSUPPORTED", result.status());
        assertNull(result.text());
        verifyNoInteractions(configs);
    }

    private LlmModelConfig model(String provider, String base) {
        LlmModelConfig model = new LlmModelConfig();
        model.setName("Local test model");
        model.setProvider(provider);
        model.setBaseUrl(base);
        model.setModelId("test-model");
        model.setTimeoutSeconds(10);
        model.setMaxTokens(600);
        model.setApiKey("test-key-not-persisted");
        model.setEnabled(true);
        return model;
    }
}
