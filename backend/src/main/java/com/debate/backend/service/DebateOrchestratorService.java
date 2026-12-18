package com.debate.backend.service;

import com.debate.backend.dto.DebateRequest;
import com.debate.backend.dto.DebateResultDto;
import com.debate.backend.dto.DebateSettingsDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Delegates multi-agent debate execution to the Python debate framework in
 * Modern-Debate-system-between-llms via backend/python/debate_runner.py and
 * streams real-time round/agent/judge events to callers.
 */
@Service
public class DebateOrchestratorService {

    private static final Logger log = LoggerFactory.getLogger(DebateOrchestratorService.class);

    public record DebateEvent(String type, Map<String, Object> data) {
    }

    public static class DebateCancelledException extends RuntimeException {
        public DebateCancelledException(String message) {
            super(message);
        }
    }

    private final ObjectMapper objectMapper;
    private final String pythonExecutable;
    private final String configuredScriptPath;
    private final String configuredFrameworkDir;
    private final ConcurrentHashMap<String, Process> activeProcesses = new ConcurrentHashMap<>();
    private final Set<String> cancelledRequests = ConcurrentHashMap.newKeySet();

    public DebateOrchestratorService(
            ObjectMapper objectMapper,
            @Value("${debate.python.executable:python}") String pythonExecutable,
            @Value("${debate.python.script:}") String configuredScriptPath,
            @Value("${debate.framework.dir:}") String configuredFrameworkDir
    ) {
        this.objectMapper = objectMapper;
        this.pythonExecutable = pythonExecutable;
        this.configuredScriptPath = configuredScriptPath;
        this.configuredFrameworkDir = configuredFrameworkDir;
    }

    public boolean stopDebate(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            return false;
        }
        cancelledRequests.add(requestId);
        Process process = activeProcesses.remove(requestId);
        if (process != null && process.isAlive()) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            log.info("Stopped active debate process for requestId={}", requestId);
            return true;
        }
        return false;
    }

    public DebateResultDto runDebate(DebateRequest request, Consumer<DebateEvent> eventListener) {
        String query = request.getQuery() == null ? "" : request.getQuery().trim();
        if (query.isBlank()) {
            throw new IllegalArgumentException("Question cannot be empty.");
        }

        DebateSettingsDto settings = request.getSettings() != null ? request.getSettings() : new DebateSettingsDto();
        validateSettings(settings);

        String requestId = (request.getRequestId() != null && !request.getRequestId().isBlank())
                ? request.getRequestId().trim()
                : UUID.randomUUID().toString();

        if (cancelledRequests.remove(requestId)) {
            throw new DebateCancelledException("Debate stopped by user.");
        }

        Path runnerScript = resolveRunnerScript();
        Path frameworkDir = resolveFrameworkDir();

        ProcessBuilder pb = new ProcessBuilder(pythonExecutable, "-u", runnerScript.toString());
        pb.environment().put("PYTHONUTF8", "1");
        pb.environment().put("DEBATE_FRAMEWORK_DIR", frameworkDir.toString());

        Process process;
        try {
            process = pb.start();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to start Python debate process: " + ex.getMessage(), ex);
        }

        activeProcesses.put(requestId, process);
        if (cancelledRequests.contains(requestId)) {
            stopDebate(requestId);
            activeProcesses.remove(requestId);
            cancelledRequests.remove(requestId);
            throw new DebateCancelledException("Debate stopped by user.");
        }

        StringBuilder stderrBuffer = new StringBuilder();
        CompletableFuture<Void> stderrReader = CompletableFuture.runAsync(() -> {
            try (BufferedReader err = new BufferedReader(
                    new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = err.readLine()) != null) {
                    log.debug("[python-debate] {}", line);
                    if (stderrBuffer.length() < 8000) {
                        stderrBuffer.append(line).append('\n');
                    }
                }
            } catch (IOException ignored) {
                // Process closed
            }
        });

        try {
            String requestJson = objectMapper.writeValueAsString(request);
            try (BufferedWriter writer = new BufferedWriter(
                    new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8))) {
                writer.write(requestJson);
                writer.flush();
            }

            DebateResultDto finalResult = null;
            String pythonError = null;

            try (BufferedReader out = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = out.readLine()) != null) {
                    if (cancelledRequests.contains(requestId)) {
                        throw new DebateCancelledException("Debate stopped by user.");
                    }
                    if (line.isBlank()) {
                        continue;
                    }
                    JsonNode eventNode = objectMapper.readTree(line);
                    String type = eventNode.path("type").asString("");
                    JsonNode dataNode = eventNode.path("data");

                    if ("error".equals(type)) {
                        pythonError = dataNode.path("error").asString("Unknown debate runner error");
                    } else if ("debate_completed".equals(type)) {
                        finalResult = objectMapper.treeToValue(dataNode.path("result"), DebateResultDto.class);
                    }

                    if (eventListener != null && !type.isBlank() && !"error".equals(type)) {
                        Map<String, Object> dataMap = objectMapper.convertValue(
                                dataNode,
                                new TypeReference<Map<String, Object>>() {
                                }
                        );
                        eventListener.accept(new DebateEvent(type, dataMap));
                    }
                }
            }

            int exitCode = process.waitFor();
            stderrReader.join();

            if (cancelledRequests.contains(requestId)) {
                throw new DebateCancelledException("Debate stopped by user.");
            }
            if (pythonError != null) {
                throw new IllegalStateException(pythonError);
            }
            if (exitCode != 0 || finalResult == null) {
                String errDetails = stderrBuffer.toString().trim();
                throw new IllegalStateException(
                        "Debate process exited with code " + exitCode
                                + (errDetails.isBlank() ? "" : ": " + errDetails)
                );
            }
            return finalResult;
        } catch (DebateCancelledException ex) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            throw new IllegalStateException("Debate interrupted", ex);
        } catch (IllegalStateException ex) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            throw ex;
        } catch (Exception ex) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            throw new IllegalStateException("Failed to execute debate algorithm: " + ex.getMessage(), ex);
        } finally {
            activeProcesses.remove(requestId);
            cancelledRequests.remove(requestId);
        }
    }

    private void validateSettings(DebateSettingsDto settings) {
        List<String> slots = List.of("agent_1", "agent_2", "agent_3", "agent_judge");
        for (String slot : slots) {
            String overrideUrl = settings.getAgentBaseUrls() != null ? settings.getAgentBaseUrls().get(slot) : null;
            String baseUrl = ProviderRegistry.resolveBaseUrl(
                    settings.getProvider(),
                    (overrideUrl != null && !overrideUrl.isBlank()) ? overrideUrl : settings.getCustomBaseUrl()
            );
            String overrideKey = settings.getAgentApiKeys() != null ? settings.getAgentApiKeys().get(slot) : null;
            String apiKey = (overrideKey != null && !overrideKey.isBlank()) ? overrideKey : settings.getApiKey();

            if (ProviderRegistry.requiresApiKey(settings.getProvider(), baseUrl)
                    && (apiKey == null || apiKey.isBlank())) {
                throw new IllegalArgumentException(
                        "API key is required. Please open the Settings page and enter your API key."
                );
            }
        }
    }

    private Path resolveRunnerScript() {
        if (configuredScriptPath != null && !configuredScriptPath.isBlank()) {
            Path p = Paths.get(configuredScriptPath).toAbsolutePath().normalize();
            if (Files.isRegularFile(p)) {
                return p;
            }
        }
        List<Path> candidates = List.of(
                Paths.get("python", "debate_runner.py"),
                Paths.get("backend", "python", "debate_runner.py")
        );
        for (Path candidate : candidates) {
            Path abs = candidate.toAbsolutePath().normalize();
            if (Files.isRegularFile(abs)) {
                return abs;
            }
        }
        throw new IllegalStateException("Could not locate python/debate_runner.py");
    }

    private Path resolveFrameworkDir() {
        if (configuredFrameworkDir != null && !configuredFrameworkDir.isBlank()) {
            Path p = Paths.get(configuredFrameworkDir).toAbsolutePath().normalize();
            if (Files.isDirectory(p)) {
                return p;
            }
        }
        List<Path> candidates = List.of(
                Paths.get("..", "Modern-Debate-system-between-llms"),
                Paths.get("Modern-Debate-system-between-llms")
        );
        for (Path candidate : candidates) {
            Path abs = candidate.toAbsolutePath().normalize();
            if (Files.isDirectory(abs)) {
                return abs;
            }
        }
        throw new IllegalStateException("Could not locate Modern-Debate-system-between-llms directory");
    }
}
