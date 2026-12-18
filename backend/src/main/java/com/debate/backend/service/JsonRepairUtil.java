package com.debate.backend.service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts and repairs JSON objects from raw LLM responses using fence stripping,
 * brace matching, and trailing comma cleanup.
 */
public final class JsonRepairUtil {

    private static final Pattern FENCE_START = Pattern.compile("```json\\s*", Pattern.CASE_INSENSITIVE);
    private static final Pattern FENCE_END = Pattern.compile("```\\s*");
    private static final Pattern TRAILING_COMMA = Pattern.compile(",\\s*([}\\]])");

    private JsonRepairUtil() {
    }

    public static JsonNode extractAndRepairJson(String rawText, ObjectMapper objectMapper) {
        if (rawText == null || rawText.isBlank()) {
            return null;
        }

        String cleaned = FENCE_START.matcher(rawText).replaceAll("");
        cleaned = FENCE_END.matcher(cleaned).replaceAll("").trim();

        JsonNode direct = tryParseObject(cleaned, objectMapper);
        if (direct != null) {
            return direct;
        }

        int startIdx = cleaned.indexOf('{');
        if (startIdx != -1) {
            int braceCount = 0;
            int endIdx = -1;
            boolean inString = false;
            boolean escape = false;

            for (int i = startIdx; i < cleaned.length(); i++) {
                char ch = cleaned.charAt(i);
                if (escape) {
                    escape = false;
                    continue;
                }
                if (ch == '\\') {
                    escape = true;
                    continue;
                }
                if (ch == '"') {
                    inString = !inString;
                    continue;
                }
                if (!inString) {
                    if (ch == '{') {
                        braceCount++;
                    } else if (ch == '}') {
                        braceCount--;
                        if (braceCount == 0) {
                            endIdx = i;
                            break;
                        }
                    }
                }
            }

            if (endIdx != -1) {
                String candidate = cleaned.substring(startIdx, endIdx + 1);
                JsonNode parsed = tryParseObject(candidate, objectMapper);
                if (parsed != null) {
                    return parsed;
                }
                String repaired = TRAILING_COMMA.matcher(candidate).replaceAll("$1");
                parsed = tryParseObject(repaired, objectMapper);
                if (parsed != null) {
                    return parsed;
                }
            }
        }

        Matcher matcher = Pattern.compile("\\{.*\\}", Pattern.DOTALL).matcher(cleaned);
        if (matcher.find()) {
            String candidate = TRAILING_COMMA.matcher(matcher.group(0)).replaceAll("$1");
            return tryParseObject(candidate, objectMapper);
        }

        return null;
    }

    private static JsonNode tryParseObject(String candidate, ObjectMapper objectMapper) {
        try {
            JsonNode node = objectMapper.readTree(candidate);
            if (node != null && node.isObject()) {
                return node;
            }
        } catch (Exception ignored) {
            // Fall through to repair steps
        }
        return null;
    }
}
