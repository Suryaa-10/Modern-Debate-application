package com.debate.backend.service;

import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Calls OpenAI-compatible Chat Completions endpoints with JSON mode fallback and retry backoff.
 */
@Service
public class LlmClientService {

    private static final int MAX_RETRIES = 3;

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public LlmClientService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .build();
    }

    public JsonNode generateStructuredJson(
            String baseUrl,
            String apiKey,
            String model,
            List<Map<String, String>> messages,
            double temperature
    ) {
        String endpoint = normalizeCompletionsEndpoint(baseUrl);
        boolean useResponseFormat = true;
        Exception lastException = null;

        for (int attempt = 0; attempt < MAX_RETRIES; attempt++) {
            try {
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("model", model);
                body.put("messages", messages);
                body.put("temperature", temperature);
                if (useResponseFormat) {
                    body.put("response_format", Map.of("type", "json_object"));
                }

                String jsonBody = objectMapper.writeValueAsString(body);
                HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                        .uri(URI.create(endpoint))
                        .timeout(Duration.ofSeconds(90))
                        .header("Content-Type", "application/json");

                if (apiKey != null && !apiKey.isBlank()) {
                    reqBuilder.header("Authorization", "Bearer " + apiKey.trim());
                }
                if (endpoint.contains("openrouter.ai")) {
                    reqBuilder.header("HTTP-Referer", "http://localhost:5173");
                    reqBuilder.header("X-Title", "Multi-Agent Debate App");
                }

                HttpResponse<String> response = httpClient.send(
                        reqBuilder.POST(HttpRequest.BodyPublishers.ofString(jsonBody)).build(),
                        HttpResponse.BodyHandlers.ofString()
                );

                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    String content = extractMessageContent(response.body());
                    JsonNode parsed = JsonRepairUtil.extractAndRepairJson(content, objectMapper);
                    if (parsed != null) {
                        return parsed;
                    }
                    throw new IllegalStateException("Model returned unparseable JSON: " + truncate(content, 180));
                }

                String errBody = response.body();
                if (response.statusCode() == 400 && useResponseFormat
                        && (errBody.toLowerCase().contains("response_format") || errBody.toLowerCase().contains("json_object"))) {
                    useResponseFormat = false;
                    continue;
                }

                if (response.statusCode() == 401 || response.statusCode() == 403) {
                    throw new IllegalStateException("Authentication failed (" + response.statusCode() + "): check your API key.");
                }

                throw new IllegalStateException("LLM API error HTTP " + response.statusCode() + ": " + truncate(errBody, 220));
            } catch (Exception ex) {
                lastException = ex;
                if (ex instanceof IllegalStateException && ex.getMessage() != null && ex.getMessage().startsWith("Authentication failed")) {
                    throw (IllegalStateException) ex;
                }
                if (attempt < MAX_RETRIES - 1) {
                    try {
                        long backoffMs = (long) (Math.pow(1.6, attempt) * 900L);
                        Thread.sleep(backoffMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Debate request interrupted", ie);
                    }
                }
            }
        }

        throw new IllegalStateException(
                lastException != null ? lastException.getMessage() : "Failed to call LLM endpoint"
        );
    }

    public String testConnection(String baseUrl, String apiKey, String model) {
        String endpoint = normalizeCompletionsEndpoint(baseUrl);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("messages", List.of(
                Map.of("role", "user", "content", "Reply with the single word: OK")
        ));

        try {
            String jsonBody = objectMapper.writeValueAsString(body);
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/json");

            if (apiKey != null && !apiKey.isBlank()) {
                reqBuilder.header("Authorization", "Bearer " + apiKey.trim());
            }

            HttpResponse<String> response = httpClient.send(
                    reqBuilder.POST(HttpRequest.BodyPublishers.ofString(jsonBody)).build(),
                    HttpResponse.BodyHandlers.ofString()
            );

            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                return extractMessageContent(response.body());
            }
            throw new IllegalStateException("HTTP " + response.statusCode() + ": " + truncate(response.body(), 240));
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Connection failed: " + ex.getMessage(), ex);
        }
    }

    public List<String> fetchAvailableModels(String baseUrl, String apiKey) {
        String endpoint = normalizeModelsEndpoint(baseUrl);
        try {
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(25))
                    .header("Accept", "application/json");

            if (apiKey != null && !apiKey.isBlank()) {
                reqBuilder.header("Authorization", "Bearer " + apiKey.trim());
            }

            HttpResponse<String> response = httpClient.send(
                    reqBuilder.GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );

            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                JsonNode root = objectMapper.readTree(response.body());
                JsonNode dataNode = root.path("data");
                if (!dataNode.isArray()) {
                    throw new IllegalStateException("Unexpected /models response format.");
                }
                java.util.List<String> models = new java.util.ArrayList<>();
                for (JsonNode item : dataNode) {
                    String id = item.path("id").asString("").trim();
                    if (!id.isBlank() && isChatModel(id)) {
                        models.add(id);
                    }
                }
                List<String> priorityOrder = List.of("llama-3.1-8b-instant", "llama-3.3-70b-versatile");
                models.sort((a, b) -> {
                    int idxA = priorityOrder.indexOf(a);
                    int idxB = priorityOrder.indexOf(b);
                    if (idxA != -1 && idxB != -1) {
                        return Integer.compare(idxA, idxB);
                    }
                    if (idxA != -1) {
                        return -1;
                    }
                    if (idxB != -1) {
                        return 1;
                    }
                    return a.compareToIgnoreCase(b);
                });
                return models;
            }
            throw new IllegalStateException("HTTP " + response.statusCode() + ": " + truncate(response.body(), 240));
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to fetch models: " + ex.getMessage(), ex);
        }
    }

    private String extractMessageContent(String responseBody) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
            if (contentNode.isMissingNode() || contentNode.isNull()) {
                return "";
            }
            return contentNode.asString("");
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid response payload from LLM API: " + ex.getMessage(), ex);
        }
    }

    private String normalizeCompletionsEndpoint(String baseUrl) {
        String clean = baseUrl == null ? "" : baseUrl.trim();
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        if (clean.endsWith("/chat/completions")) {
            return clean;
        }
        return clean + "/chat/completions";
    }

    private String normalizeModelsEndpoint(String baseUrl) {
        String clean = baseUrl == null ? "" : baseUrl.trim();
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        if (clean.endsWith("/chat/completions")) {
            clean = clean.substring(0, clean.length() - "/chat/completions".length());
        }
        if (clean.endsWith("/models")) {
            return clean;
        }
        return clean + "/models";
    }

    private boolean isChatModel(String id) {
        String lower = id.toLowerCase();
        return !lower.contains("whisper")
                && !lower.contains("tts")
                && !lower.contains("playai")
                && !lower.contains("guard")
                && !lower.contains("safeguard")
                && !lower.contains("embedding")
                && !lower.contains("moderation")
                && !lower.contains("dall-e")
                && !lower.contains("sora")
                && !lower.contains("realtime")
                && !lower.contains("transcribe");
    }

    private String truncate(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        return text.length() <= maxLen ? text : text.substring(0, maxLen) + "...";
    }
}
