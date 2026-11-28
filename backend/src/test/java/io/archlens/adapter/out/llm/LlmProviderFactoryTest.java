package io.archlens.adapter.out.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.application.port.out.LlmPort;
import io.archlens.application.port.out.LlmPort.LlmCompletion;
import io.archlens.application.port.out.LlmPort.LlmRequest;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LlmProviderFactoryTest {

    private static LlmSettings settings(String provider, String model) {
        return new LlmSettings(provider, model, Duration.ofSeconds(30),
                new LlmSettings.ClaudeCliSettings("claude", List.of()),
                new LlmSettings.CommandSettings("kiro", List.of("kiro-cli", "{prompt}"), CommandLineLlm.OutputFormat.TEXT),
                new LlmSettings.OllamaSettings("http://localhost:11434", 32768),
                new LlmSettings.OpenAiSettings("https://api.example.com/v1", "k", "max_tokens"),
                new LlmSettings.AnthropicSettings("k", "", "high", "default"));
    }

    @ParameterizedTest
    @CsvSource({
            "claude-cli, '',     claude-cli, CommandLineLlm",
            "CLAUDE-CLI, opus,   claude-cli, CommandLineLlm",
            "command,    '',     kiro,       CommandLineLlm",
            "ollama,     llama3, ollama,     OllamaLlm",
            "openai,     m,      openai,     OpenAiCompatibleLlm",
            "anthropic,  '',     anthropic,  AnthropicApiLlm"
    })
    void createsConfiguredProvider(String provider, String model, String expectedId, String expectedClass) {
        LlmPort llm = LlmProviderFactory.create(settings(provider, model), new ObjectMapper(), HttpClient.newHttpClient());

        assertThat(llm.provider()).isEqualTo(expectedId);
        assertThat(llm.getClass().getSimpleName()).isEqualTo(expectedClass);
    }

    @Test
    void unknownProviderListsSupportedOnes() {
        assertThatThrownBy(() -> LlmProviderFactory.create(settings("gpt-cli", ""), new ObjectMapper(), HttpClient.newHttpClient()))
                .hasMessageContaining("claude-cli, command, ollama, openai, anthropic");
    }

    @Test
    void settingsNeverPrintKeys() {
        assertThat(settings("openai", "m").toString()).doesNotContain("=k,").contains("apiKey=****");
    }

    @Test
    void meteredDecoratorRecordsLatencyAndTokens() {
        var registry = new SimpleMeterRegistry();
        LlmPort inner = new LlmPort() {
            public String provider() { return "stub"; }
            public LlmCompletion complete(LlmRequest r) { return new LlmCompletion("{}", "m", 100, 20); }
        };

        new MeteredLlm(inner, registry).complete(new LlmRequest("s", "p", null, 10));

        assertThat(registry.timer("archlens.llm.requests", "provider", "stub", "outcome", "success").count()).isEqualTo(1);
        assertThat(registry.counter("archlens.llm.tokens", "provider", "stub", "direction", "input").count()).isEqualTo(100);
        assertThat(registry.counter("archlens.llm.tokens", "provider", "stub", "direction", "output").count()).isEqualTo(20);
    }
}
