package com.debate.backend;

import com.debate.backend.dto.DebateRequest;
import com.debate.backend.dto.DebateResultDto;
import com.debate.backend.dto.DebateSettingsDto;
import com.debate.backend.service.DebateOrchestratorService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DebateOrchestratorServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private Path findBackendPythonDir() {
        Path p1 = Paths.get("python").toAbsolutePath().normalize();
        if (Files.isDirectory(p1)) {
            return p1;
        }
        return Paths.get("backend", "python").toAbsolutePath().normalize();
    }

    private Path findFrameworkDir() {
        Path p1 = Paths.get("..", "Modern-Debate-system-between-llms").toAbsolutePath().normalize();
        if (Files.isDirectory(p1)) {
            return p1;
        }
        return Paths.get("Modern-Debate-system-between-llms").toAbsolutePath().normalize();
    }

    private Path createMockedRunnerWrapper(Path tempDir, double confidence) throws Exception {
        Path runnerDir = findBackendPythonDir();
        String script = String.format("""
                import asyncio, json, sys
                sys.path.insert(0, r'%s')
                import debate_runner

                async def fake_generate(self, agent_name, messages, response_schema=None, retries=3, **kwargs):
                    if agent_name == 'agent_judge':
                        return json.dumps({
                            'query': 'What is 6 * 7?',
                            'reasoning': 'Consensus synthesized from debate transcript.',
                            'final_answer': '42',
                            'confidence_score': 0.92
                        })
                    return json.dumps({
                        'agent_name': agent_name,
                        'reasoning': 'Step-by-step calculation.',
                        'final_answer': '42',
                        'confidence_score': %.2f
                    })

                debate_runner.ConfiguredModelManager.generate_response = fake_generate
                asyncio.run(debate_runner.main())
                """, runnerDir.toString(), confidence);
        Path wrapper = tempDir.resolve("test_runner.py");
        Files.writeString(wrapper, script);
        return wrapper;
    }

    @Test
    void triggersEarlyExitUsingModernDebateFramework(@TempDir Path tempDir) throws Exception {
        Path wrapper = createMockedRunnerWrapper(tempDir, 0.85);
        DebateOrchestratorService service = new DebateOrchestratorService(
                objectMapper,
                "python",
                wrapper.toString(),
                findFrameworkDir().toString()
        );

        DebateRequest req = new DebateRequest();
        req.setQuery("What is 6 * 7?");
        DebateSettingsDto settings = new DebateSettingsDto();
        settings.setProvider("groq");
        settings.setApiKey("test-key");
        settings.setMaxRounds(5);
        settings.setEarlyExitEnabled(true);
        settings.setEarlyExitConfidenceThreshold(0.80);
        req.setSettings(settings);

        List<String> eventTypes = new ArrayList<>();
        DebateResultDto result = service.runDebate(req, event -> eventTypes.add(event.type()));

        assertTrue(result.isEarlyExit());
        assertEquals(1, result.getRoundsCompleted());
        assertEquals("42", result.getFinalConsensus().getFinalAnswer());
        assertTrue(eventTypes.contains("debate_started"));
        assertTrue(eventTypes.contains("early_exit"));
        assertTrue(eventTypes.contains("judge_started"));
        assertTrue(eventTypes.contains("debate_completed"));
    }

    @Test
    void continuesAllRoundsWhenConfidenceBelowThreshold(@TempDir Path tempDir) throws Exception {
        Path wrapper = createMockedRunnerWrapper(tempDir, 0.70);
        DebateOrchestratorService service = new DebateOrchestratorService(
                objectMapper,
                "python",
                wrapper.toString(),
                findFrameworkDir().toString()
        );

        DebateRequest req = new DebateRequest();
        req.setQuery("What is 6 * 7?");
        DebateSettingsDto settings = new DebateSettingsDto();
        settings.setProvider("groq");
        settings.setApiKey("test-key");
        settings.setMaxRounds(3);
        settings.setEarlyExitEnabled(true);
        settings.setEarlyExitConfidenceThreshold(0.85);
        req.setSettings(settings);

        DebateResultDto result = service.runDebate(req, null);
        assertFalse(result.isEarlyExit());
        assertEquals(3, result.getRoundsCompleted());
    }

    @Test
    void rejectsMissingApiKeyForCloudProvider() {
        DebateOrchestratorService service = new DebateOrchestratorService(
                objectMapper,
                "python",
                "",
                findFrameworkDir().toString()
        );

        DebateRequest req = new DebateRequest();
        req.setQuery("Test question");
        DebateSettingsDto settings = new DebateSettingsDto();
        settings.setProvider("groq");
        settings.setApiKey("");
        req.setSettings(settings);

        assertThrows(IllegalArgumentException.class, () -> service.runDebate(req, null));
    }

    @Test
    void rejectsBlankQuery() {
        DebateOrchestratorService service = new DebateOrchestratorService(
                objectMapper,
                "python",
                "",
                findFrameworkDir().toString()
        );

        DebateRequest req = new DebateRequest();
        req.setQuery("   ");
        assertThrows(IllegalArgumentException.class, () -> service.runDebate(req, null));
    }

    @Test
    void stopsActiveDebateProcessOnStopRequest(@TempDir Path tempDir) throws Exception {
        Path slowScript = tempDir.resolve("slow_runner.py");
        Files.writeString(slowScript, """
                import sys, time
                _ = sys.stdin.read()
                print('{"type":"debate_started","data":{"maxRounds":3}}', flush=True)
                time.sleep(15)
                """);

        DebateOrchestratorService service = new DebateOrchestratorService(
                objectMapper,
                "python",
                slowScript.toString(),
                findFrameworkDir().toString()
        );

        DebateRequest req = new DebateRequest();
        req.setRequestId("stop-test-1");
        req.setQuery("Slow debate");
        DebateSettingsDto settings = new DebateSettingsDto();
        settings.setProvider("groq");
        settings.setApiKey("test-key");
        req.setSettings(settings);

        CompletableFuture<DebateResultDto> future = CompletableFuture.supplyAsync(
                () -> service.runDebate(req, event -> {
                    if ("debate_started".equals(event.type())) {
                        service.stopDebate("stop-test-1");
                    }
                })
        );

        ExecutionException ex = assertThrows(ExecutionException.class, future::get);
        assertTrue(ex.getCause() instanceof DebateOrchestratorService.DebateCancelledException);
    }
}
