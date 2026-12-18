package com.debate.backend.controller;

import com.debate.backend.dto.DebateRequest;
import com.debate.backend.dto.DebateResultDto;
import com.debate.backend.dto.TestConnectionRequest;
import com.debate.backend.dto.TestConnectionResponse;
import com.debate.backend.service.DebateOrchestratorService;
import com.debate.backend.service.LlmClientService;
import com.debate.backend.service.ProviderRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@RestController
@RequestMapping("/api")
public class DebateController {

    private final DebateOrchestratorService orchestratorService;
    private final LlmClientService llmClientService;
    private final ObjectMapper objectMapper;
    private final ExecutorService sseExecutor = Executors.newCachedThreadPool();

    public DebateController(
            DebateOrchestratorService orchestratorService,
            LlmClientService llmClientService,
            ObjectMapper objectMapper
    ) {
        this.orchestratorService = orchestratorService;
        this.llmClientService = llmClientService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of("status", "ok", "service", "multi-agent-debate-backend");
    }

    @GetMapping("/providers")
    public List<ProviderRegistry.ProviderMetadata> providers() {
        return ProviderRegistry.getAllProviders();
    }

    @PostMapping("/debate/test-connection")
    public ResponseEntity<TestConnectionResponse> testConnection(@RequestBody TestConnectionRequest req) {
        long startNs = System.nanoTime();
        String baseUrl = ProviderRegistry.resolveBaseUrl(req.getProvider(), req.getBaseUrl());
        List<String> modelsToTest = new java.util.ArrayList<>();
        if (req.getModels() != null && !req.getModels().isEmpty()) {
            for (String m : req.getModels()) {
                if (m != null && !m.isBlank() && !modelsToTest.contains(m.trim())) {
                    modelsToTest.add(m.trim());
                }
            }
        }
        if (modelsToTest.isEmpty()) {
            String fallbackModel = (req.getModel() != null && !req.getModel().isBlank())
                    ? req.getModel().trim()
                    : "llama-3.1-8b-instant";
            modelsToTest.add(fallbackModel);
        }
        String joinedModels = String.join(", ", modelsToTest);

        if (ProviderRegistry.requiresApiKey(req.getProvider(), baseUrl)
                && (req.getApiKey() == null || req.getApiKey().isBlank())) {
            return ResponseEntity.badRequest().body(
                    new TestConnectionResponse(false, "Please provide an API key for " + req.getProvider(), joinedModels, 0)
            );
        }

        try {
            String lastReply = "";
            for (String candidateModel : modelsToTest) {
                try {
                    lastReply = llmClientService.testConnection(baseUrl, req.getApiKey(), candidateModel);
                } catch (Exception modelEx) {
                    long latencyMs = (System.nanoTime() - startNs) / 1_000_000L;
                    return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(
                            new TestConnectionResponse(
                                    false,
                                    "Endpoint `" + baseUrl + "` rejected model `" + candidateModel + "`: " + modelEx.getMessage(),
                                    candidateModel,
                                    latencyMs
                            )
                    );
                }
            }
            long latencyMs = (System.nanoTime() - startNs) / 1_000_000L;
            return ResponseEntity.ok(new TestConnectionResponse(
                    true,
                    "Connected! Verified " + modelsToTest.size() + " model(s): " + joinedModels
                            + " (sample reply: " + lastReply.trim() + ")",
                    joinedModels,
                    latencyMs
            ));
        } catch (Exception ex) {
            long latencyMs = (System.nanoTime() - startNs) / 1_000_000L;
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(
                    new TestConnectionResponse(false, ex.getMessage(), joinedModels, latencyMs)
            );
        }
    }

    @PostMapping("/debate/models")
    public ResponseEntity<?> listAvailableModels(@RequestBody TestConnectionRequest req) {
        String baseUrl = ProviderRegistry.resolveBaseUrl(req.getProvider(), req.getBaseUrl());
        if (ProviderRegistry.requiresApiKey(req.getProvider(), baseUrl)
                && (req.getApiKey() == null || req.getApiKey().isBlank())) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Please provide an API key to fetch available models.",
                    "models", List.of()
            ));
        }

        try {
            List<String> models = llmClientService.fetchAvailableModels(baseUrl, req.getApiKey());
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "Loaded " + models.size() + " available model(s).",
                    "models", models
            ));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of(
                    "success", false,
                    "message", ex.getMessage() != null ? ex.getMessage() : "Failed to load models.",
                    "models", List.of()
            ));
        }
    }

    @PostMapping("/debate/run")
    public ResponseEntity<?> runDebate(@RequestBody DebateRequest request) {
        try {
            DebateResultDto result = orchestratorService.runDebate(request, null);
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", ex.getMessage() != null ? ex.getMessage() : "Debate execution failed"));
        }
    }

    @PostMapping(value = "/debate/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamDebate(@RequestBody DebateRequest request) {
        if (request.getRequestId() == null || request.getRequestId().isBlank()) {
            request.setRequestId(UUID.randomUUID().toString());
        }
        String requestId = request.getRequestId();
        SseEmitter emitter = new SseEmitter(600_000L);
        emitter.onTimeout(() -> orchestratorService.stopDebate(requestId));
        emitter.onError(err -> orchestratorService.stopDebate(requestId));

        sseExecutor.execute(() -> {
            try {
                orchestratorService.runDebate(
                        request,
                        event -> sendEvent(emitter, requestId, event.type(), event.data())
                );
                emitter.complete();
            } catch (DebateOrchestratorService.DebateCancelledException ex) {
                sendEvent(emitter, requestId, "cancelled", Map.of("message", ex.getMessage()));
                emitter.complete();
            } catch (Exception ex) {
                sendEvent(emitter, requestId, "error", Map.of(
                        "error", ex.getMessage() != null ? ex.getMessage() : "Debate execution failed"
                ));
                emitter.complete();
            }
        });
        return emitter;
    }

    @PostMapping("/debate/stop")
    public ResponseEntity<Map<String, Object>> stopDebate(@RequestBody Map<String, String> body) {
        String requestId = body != null ? body.get("requestId") : null;
        boolean stopped = orchestratorService.stopDebate(requestId);
        return ResponseEntity.ok(Map.of("stopped", stopped, "requestId", requestId != null ? requestId : ""));
    }

    private synchronized void sendEvent(SseEmitter emitter, String requestId, String name, Object payload) {
        try {
            String json = objectMapper.writeValueAsString(payload);
            emitter.send(SseEmitter.event().name(name).data(json));
        } catch (IOException ignored) {
            orchestratorService.stopDebate(requestId);
        }
    }
}
