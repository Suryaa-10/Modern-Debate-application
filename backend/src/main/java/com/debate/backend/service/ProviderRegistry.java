package com.debate.backend.service;

import java.util.List;
import java.util.Map;

/**
 * Registry of supported OpenAI-compatible LLM providers and curated model presets.
 */
public final class ProviderRegistry {

    public record ProviderMetadata(
            String id,
            String name,
            String defaultBaseUrl,
            boolean requiresApiKey,
            List<String> suggestedModels
    ) {
    }

    private static final List<ProviderMetadata> PROVIDERS = List.of(
            new ProviderMetadata(
                    "groq",
                    "Groq",
                    "https://api.groq.com/openai/v1",
                    true,
                    List.of(
                            "llama-3.1-8b-instant",
                            "llama-3.3-70b-versatile",
                            "mixtral-8x7b-32768",
                            "gemma2-9b-it",
                            "qwen/qwen3-32b"
                    )
            ),
            new ProviderMetadata(
                    "openrouter",
                    "OpenRouter",
                    "https://openrouter.ai/api/v1",
                    true,
                    List.of(
                            "qwen/qwen-2.5-72b-instruct",
                            "meta-llama/llama-3.3-70b-instruct",
                            "anthropic/claude-3.5-sonnet",
                            "openai/gpt-4o-mini",
                            "google/gemini-2.0-flash-001",
                            "deepseek/deepseek-chat"
                    )
            ),
            new ProviderMetadata(
                    "openai",
                    "OpenAI",
                    "https://api.openai.com/v1",
                    true,
                    List.of(
                            "gpt-4o-mini",
                            "gpt-4o",
                            "gpt-4.1-mini",
                            "o3-mini"
                    )
            ),
            new ProviderMetadata(
                    "gemini",
                    "Google Gemini (OpenAI API)",
                    "https://generativelanguage.googleapis.com/v1beta/openai",
                    true,
                    List.of(
                            "gemini-2.5-flash",
                            "gemini-2.5-pro",
                            "gemini-2.0-flash"
                    )
            ),
            new ProviderMetadata(
                    "custom",
                    "Custom OpenAI-Compatible (Ollama / LM Studio / Proxy)",
                    "http://localhost:11434/v1",
                    false,
                    List.of(
                            "llama3.1",
                            "qwen2.5",
                            "mistral"
                    )
            )
    );

    private static final Map<String, String> BASE_URL_MAP = Map.of(
            "groq", "https://api.groq.com/openai/v1",
            "openrouter", "https://openrouter.ai/api/v1",
            "openai", "https://api.openai.com/v1",
            "gemini", "https://generativelanguage.googleapis.com/v1beta/openai",
            "custom", "http://localhost:11434/v1"
    );

    private ProviderRegistry() {
    }

    public static List<ProviderMetadata> getAllProviders() {
        return PROVIDERS;
    }

    public static String resolveBaseUrl(String provider, String customBaseUrl) {
        if (customBaseUrl != null && !customBaseUrl.isBlank()) {
            return stripTrailingSlash(customBaseUrl.trim());
        }
        String key = provider == null ? "groq" : provider.trim().toLowerCase();
        return BASE_URL_MAP.getOrDefault(key, BASE_URL_MAP.get("groq"));
    }

    public static boolean requiresApiKey(String provider, String resolvedBaseUrl) {
        String key = provider == null ? "groq" : provider.trim().toLowerCase();
        if ("custom".equals(key)) {
            return false;
        }
        return resolvedBaseUrl == null || !resolvedBaseUrl.contains("localhost");
    }

    private static String stripTrailingSlash(String url) {
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }
}
