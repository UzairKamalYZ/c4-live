package io.archlens.adapter.out.llm;

import java.time.Duration;
import java.util.List;

/**
 * Provider selection and per-provider options (bound from {@code archlens.llm.*} / env vars).
 *
 * @param provider claude-cli | command | ollama | openai | anthropic
 * @param model    provider-specific model id; blank = provider default
 */
public record LlmSettings(
        String provider,
        String model,
        Duration timeout,
        ClaudeCliSettings claudeCli,
        CommandSettings command,
        OllamaSettings ollama,
        OpenAiSettings openai,
        AnthropicSettings anthropic) {

    public record ClaudeCliSettings(String executable, List<String> extraArgs) {
    }

    /** @param template argv with placeholders {system} {model} {prompt} {prompt_file} {max_tokens} */
    public record CommandSettings(String name, List<String> template, CommandLineLlm.OutputFormat output) {
    }

    public record OllamaSettings(String baseUrl, int contextTokens) {
    }

    public record OpenAiSettings(String baseUrl, String apiKey, String maxTokensField) {
        @Override
        public String toString() {
            return "OpenAiSettings[baseUrl=" + baseUrl + ", apiKey=****]";
        }
    }

    public record AnthropicSettings(String apiKey, String baseUrl, String effort, String fallbacks) {
        @Override
        public String toString() {
            return "AnthropicSettings[baseUrl=" + baseUrl + ", apiKey=****, effort=" + effort + "]";
        }
    }
}
