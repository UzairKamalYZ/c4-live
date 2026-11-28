package io.archlens.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.adapter.out.json.JacksonC4JsonCodec;
import io.archlens.adapter.out.llm.CommandLineLlm;
import io.archlens.adapter.out.llm.LlmProviderFactory;
import io.archlens.adapter.out.llm.LlmSettings;
import io.archlens.adapter.out.llm.MeteredLlm;
import io.archlens.application.port.out.C4JsonCodecPort;
import io.archlens.application.port.out.LlmPort;
import io.archlens.application.service.ModelGenerationService;
import io.archlens.domain.prompt.LlmBudget;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LlmConfig.LlmProperties.class)
class LlmConfig {

    @ConfigurationProperties("archlens.llm")
    record LlmProperties(
            String provider,
            String model,
            Duration timeout,
            int maxInputTokens,
            int maxOutputTokens,
            int maxTotalTokens,
            int excerptTokenBudget,
            int maxRepairAttempts,
            ClaudeCli claudeCli,
            Command command,
            Ollama ollama,
            OpenAi openai,
            Anthropic anthropic) {

        record ClaudeCli(String executable, List<String> extraArgs) {
        }

        record Command(String name, List<String> template, CommandLineLlm.OutputFormat output) {
        }

        record Ollama(String baseUrl, int contextTokens) {
        }

        record OpenAi(String baseUrl, String apiKey, String maxTokensField) {
            @Override
            public String toString() {
                return "OpenAi[baseUrl=" + baseUrl + ", apiKey=****]";
            }
        }

        record Anthropic(String apiKey, String baseUrl, String effort, String fallbacks) {
            @Override
            public String toString() {
                return "Anthropic[baseUrl=" + baseUrl + ", apiKey=****]";
            }
        }

        LlmSettings toSettings() {
            return new LlmSettings(provider, model, timeout,
                    new LlmSettings.ClaudeCliSettings(claudeCli.executable(), claudeCli.extraArgs()),
                    new LlmSettings.CommandSettings(command.name(), command.template(), command.output()),
                    new LlmSettings.OllamaSettings(ollama.baseUrl(), ollama.contextTokens()),
                    new LlmSettings.OpenAiSettings(openai.baseUrl(), openai.apiKey(), openai.maxTokensField()),
                    new LlmSettings.AnthropicSettings(anthropic.apiKey(), anthropic.baseUrl(), anthropic.effort(),
                            anthropic.fallbacks()));
        }
    }

    @Bean
    LlmPort llm(LlmProperties p, ObjectMapper json, MeterRegistry registry) {
        var http = HttpClient.newBuilder().proxy(ProxySelector.getDefault()).connectTimeout(Duration.ofSeconds(10)).build();
        return new MeteredLlm(LlmProviderFactory.create(p.toSettings(), json, http), registry);
    }

    @Bean
    LlmBudget llmBudget(LlmProperties p) {
        return new LlmBudget(p.maxInputTokens(), p.maxOutputTokens(), p.maxTotalTokens(), p.excerptTokenBudget(),
                p.maxRepairAttempts());
    }

    @Bean
    C4JsonCodecPort c4JsonCodec(ObjectMapper json) {
        return new JacksonC4JsonCodec(json);
    }

    @Bean
    ModelGenerationService modelGenerationService(LlmPort llm, C4JsonCodecPort codec, LlmBudget budget, Clock clock) {
        return new ModelGenerationService(llm, codec, budget, clock);
    }
}
