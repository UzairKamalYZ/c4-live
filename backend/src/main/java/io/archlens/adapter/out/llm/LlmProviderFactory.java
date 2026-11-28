package io.archlens.adapter.out.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.application.port.out.LlmPort;

import java.net.http.HttpClient;
import java.util.List;
import java.util.Locale;

/**
 * The one place that maps a provider id to an adapter. To add a provider (Gemini, Bedrock, …):
 * implement {@link LlmPort}, add a case here and a settings record in {@link LlmSettings}.
 * CLIs usually need no code at all: use provider "command" with a template.
 */
public final class LlmProviderFactory {

    public static final List<String> PROVIDERS = List.of("claude-cli", "command", "ollama", "openai", "anthropic");

    private LlmProviderFactory() {
    }

    public static LlmPort create(LlmSettings s, ObjectMapper json, HttpClient http) {
        String provider = s.provider() == null ? "claude-cli" : s.provider().strip().toLowerCase(Locale.ROOT);
        return switch (provider) {
            case "claude-cli" -> ClaudeCli.create(s.claudeCli().executable(), s.claudeCli().extraArgs(), s.model(),
                    s.timeout(), json);
            case "command" -> new CommandLineLlm(
                    s.command().name() == null || s.command().name().isBlank() ? "command" : s.command().name(),
                    s.command().template(), s.model(), s.command().output(), s.timeout(), json);
            case "ollama" -> new OllamaLlm(http, json, s.ollama().baseUrl(), s.model(), s.ollama().contextTokens(),
                    s.timeout());
            case "openai" -> new OpenAiCompatibleLlm(http, json, s.openai().baseUrl(), s.openai().apiKey(), s.model(),
                    s.openai().maxTokensField(), s.timeout());
            case "anthropic" -> new AnthropicApiLlm(s.anthropic().apiKey(), s.anthropic().baseUrl(), s.model(),
                    s.anthropic().effort(), s.anthropic().fallbacks(), s.timeout());
            default -> throw new IllegalArgumentException("Unknown ARCHLENS_LLM_PROVIDER '" + s.provider()
                    + "'. Supported: " + String.join(", ", PROVIDERS));
        };
    }
}
