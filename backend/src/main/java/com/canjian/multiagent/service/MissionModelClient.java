package com.canjian.multiagent.service;

import com.canjian.multiagent.model.LlmModelConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Bounded, tool-free planning call; never persists provider credentials or response headers. */
@Service
public class MissionModelClient {
    private static final int MAX_BODY_BYTES = 256 * 1024;
    public record Message(String role, String content) {}
    public record Result(String status, String text, String modelUsed, String errorCode) {}

    private final ObjectMapper json;
    private final ConfigManagementService configs;

    public MissionModelClient(ObjectMapper json, ConfigManagementService configs) {
        this.json = json;
        this.configs = configs;
    }

    public Result complete(LlmModelConfig model, String system, List<Message> conversation) {
        String provider = model.getProvider() == null ? "" : model.getProvider().trim().toUpperCase(Locale.ROOT);
        String modelUsed = model.getName() + " [" + model.getModelId() + "]";
        if (!List.of("OPENAI", "OPENAI_COMPATIBLE", "DEEPSEEK", "QWEN", "ZHIPU", "ANTHROPIC", "GEMINI", "OLLAMA").contains(provider)) {
            return new Result("UNSUPPORTED", null, modelUsed, "UNSUPPORTED_PROVIDER");
        }
        String base = model.getBaseUrl() == null ? "" : model.getBaseUrl().trim().replaceAll("/+$", "");
        if (base.isEmpty() || base.length() > 500) return new Result("FAILED", null, modelUsed, "INVALID_ENDPOINT");
        String endpointError = configs.validateSafeHttpUrl(base, "OLLAMA".equals(provider));
        if (endpointError != null) return new Result("FAILED", null, modelUsed, "ENDPOINT_DENIED");
        String apiKey = model.getApiKey() == null ? "" : model.getApiKey().trim();
        if (!"OLLAMA".equals(provider) && apiKey.isEmpty()) return new Result("FAILED", null, modelUsed, "MISSING_API_KEY");
        try {
            URI endpoint = endpoint(base, provider, model.getModelId());
            if (endpoint.getUserInfo() != null || endpoint.getRawFragment() != null || endpoint.getRawQuery() != null ||
                    !endpoint.getHost().equalsIgnoreCase(URI.create(base).getHost())) {
                return new Result("FAILED", null, modelUsed, "INVALID_ENDPOINT");
            }
            Map<String, Object> body = body(provider, model, system, conversation);
            byte[] payload = json.writeValueAsBytes(body);
            if (payload.length > 32 * 1024) return new Result("FAILED", null, modelUsed, "CONTEXT_TOO_LARGE");
            int timeout = Math.max(10, Math.min(60, model.getTimeoutSeconds() == null ? 30 : model.getTimeoutSeconds()));
            HttpRequest.Builder request = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofSeconds(timeout)).header("Content-Type", "application/json")
                    .header("Accept", "application/json").POST(HttpRequest.BodyPublishers.ofByteArray(payload));
            switch (provider) {
                case "ANTHROPIC" -> request.header("x-api-key", apiKey).header("anthropic-version", "2023-06-01");
                case "GEMINI" -> request.header("x-goog-api-key", apiKey);
                case "OLLAMA" -> { if (!apiKey.isEmpty()) request.header("Authorization", "Bearer " + apiKey); }
                default -> request.header("Authorization", "Bearer " + apiKey);
            }
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6))
                    .followRedirects(HttpClient.Redirect.NEVER).build();
            HttpResponse<InputStream> response = client.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream input = response.body()) {
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    return new Result("FAILED", null, modelUsed, "HTTP_" + response.statusCode());
                }
                byte[] bytes = boundedRead(input);
                JsonNode root = json.readTree(bytes);
                String text = extractText(provider, root);
                if (text == null || text.isBlank()) return new Result("FAILED", null, modelUsed, "EMPTY_MODEL_RESPONSE");
                return new Result("RESPONDED", text.substring(0, Math.min(text.length(), 16_000)), modelUsed, null);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result("FAILED", null, modelUsed, "INTERRUPTED");
        } catch (Exception e) {
            // Do not return exception messages: HTTP clients can embed credential-bearing URLs.
            return new Result("FAILED", null, modelUsed, "MODEL_REQUEST_FAILED");
        }
    }

    private URI endpoint(String base, String provider, String modelId) {
        if ("OLLAMA".equals(provider)) {
            String root = base.endsWith("/v1") ? base.substring(0, base.length() - 3) : base;
            return URI.create(root.endsWith("/api/chat") ? root : root.endsWith("/api") ? root + "/chat" : root + "/api/chat");
        }
        if ("ANTHROPIC".equals(provider)) return URI.create(base.endsWith("/messages") ? base : base + "/messages");
        if ("GEMINI".equals(provider)) {
            if (modelId == null || !modelId.matches("[A-Za-z0-9._-]{1,160}")) throw new IllegalArgumentException("Invalid model id");
            String root = base.endsWith("/models") ? base : base + "/models";
            return URI.create(root + "/" + modelId + ":generateContent");
        }
        return URI.create(base.endsWith("/chat/completions") ? base : base + "/chat/completions");
    }

    private Map<String, Object> body(String provider, LlmModelConfig model, String system, List<Message> messages) {
        int maxTokens = Math.max(256, Math.min(1200, model.getMaxTokens() == null ? 800 : model.getMaxTokens()));
        List<Map<String, String>> standard = new ArrayList<>();
        standard.add(Map.of("role", "system", "content", system));
        for (Message m : messages) standard.add(Map.of("role", "ASSISTANT".equals(m.role()) ? "assistant" : "user", "content", m.content()));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model.getModelId());
        if ("ANTHROPIC".equals(provider)) {
            body.put("system", system);
            body.put("messages", standard.subList(1, standard.size()));
            body.put("max_tokens", maxTokens);
        } else if ("GEMINI".equals(provider)) {
            body.remove("model");
            body.put("systemInstruction", Map.of("parts", List.of(Map.of("text", system))));
            List<Map<String, Object>> contents = new ArrayList<>();
            for (Message m : messages) contents.add(Map.of("role", "ASSISTANT".equals(m.role()) ? "model" : "user",
                    "parts", List.of(Map.of("text", m.content()))));
            body.put("contents", contents);
            body.put("generationConfig", Map.of("maxOutputTokens", maxTokens, "temperature", 0.2));
        } else if ("OLLAMA".equals(provider)) {
            body.put("messages", standard);
            body.put("stream", false);
            body.put("format", "json");
            body.put("options", Map.of("temperature", 0.2, "num_predict", maxTokens));
        } else {
            body.put("messages", standard);
            body.put("max_tokens", maxTokens);
            body.put("temperature", 0.2);
        }
        return body;
    }

    private String extractText(String provider, JsonNode root) {
        JsonNode content;
        if ("ANTHROPIC".equals(provider)) {
            content = root.path("content");
            StringBuilder out = new StringBuilder();
            for (JsonNode part : content) if (part.path("text").isTextual()) out.append(part.path("text").asText());
            return out.toString();
        }
        if ("GEMINI".equals(provider)) {
            StringBuilder out = new StringBuilder();
            for (JsonNode part : root.path("candidates").path(0).path("content").path("parts"))
                if (part.path("text").isTextual()) out.append(part.path("text").asText());
            return out.toString();
        }
        content = "OLLAMA".equals(provider) ? root.path("message").path("content") : root.path("choices").path(0).path("message").path("content");
        if (content.isTextual()) return content.asText();
        if (content.isArray()) {
            StringBuilder out = new StringBuilder();
            for (JsonNode part : content) if (part.path("text").isTextual()) out.append(part.path("text").asText());
            return out.toString();
        }
        return null;
    }

    private byte[] boundedRead(InputStream input) throws Exception {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            int read;
            while ((read = input.read(chunk)) >= 0) {
                if (read == 0) continue;
                if (out.size() + read > MAX_BODY_BYTES) throw new IllegalArgumentException("Model response too large");
                out.write(chunk, 0, read);
            }
            return out.toByteArray();
        }
    }
}
