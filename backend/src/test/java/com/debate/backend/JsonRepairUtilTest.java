package com.debate.backend;

import com.debate.backend.service.JsonRepairUtil;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class JsonRepairUtilTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void repairsMarkdownFenceAndTrailingComma() {
        String raw = """
                Here is my response:
                ```json
                {
                  "agent_name": "agent_1",
                  "reasoning": "Step 1 -> Step 2",
                  "final_answer": "42",
                  "confidence_score": 0.92,
                }
                ```
                """;

        JsonNode node = JsonRepairUtil.extractAndRepairJson(raw, objectMapper);
        assertNotNull(node);
        assertEquals("42", node.path("final_answer").asString());
        assertEquals(0.92, node.path("confidence_score").asDouble(), 0.001);
    }
}
