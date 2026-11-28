package io.archlens.adapter.out.llm;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.InternalServerException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import io.archlens.application.port.out.LlmPort;

import java.time.Duration;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Claude via the Anthropic Messages API (official Java SDK). Adaptive thinking is the model
 * default and is left on; depth is controlled with {@code effort}. Server-side refusal
 * fallbacks are requested unless disabled.
 */
public class AnthropicApiLlm implements LlmPort {

    static final String DEFAULT_MODEL = "claude-opus-5-5";
    static final String FALLBACK_BETA = "server-side-fallback-2026-07-01";

    private final AnthropicClient client;
    private final String model;
    private final OutputConfig.Effort effort;
    private final String fallbacks;

    /**
     * @param apiKey    blank ⇒ the SDK resolves credentials from the environment (ANTHROPIC_API_KEY, profiles, …)
     * @param baseUrl   blank ⇒ default API endpoint
     * @param fallbacks "default" (recommended) or blank to disable server-side refusal fallbacks
     */
    public AnthropicApiLlm(String apiKey, String baseUrl, String model, String effort, String fallbacks, Duration timeout) {
        var builder = (apiKey == null || apiKey.isBlank()) ? AnthropicOkHttpClient.builder().fromEnv()
                : AnthropicOkHttpClient.builder().apiKey(apiKey);
        if (baseUrl != null && !baseUrl.isBlank()) builder.baseUrl(baseUrl);
        this.client = builder.timeout(timeout).build();
        this.model = model == null || model.isBlank() ? DEFAULT_MODEL : model;
        this.effort = effort(effort);
        this.fallbacks = fallbacks == null ? "" : fallbacks.strip();
    }

    @Override
    public String provider() {
        return "anthropic";
    }

    @Override
    public LlmCompletion complete(LlmRequest request) {
        var params = MessageCreateParams.builder()
                .model(model)
                .maxTokens((long) request.maxOutputTokens())
                .system(request.system())
                .addUserMessage(request.prompt())
                .outputConfig(OutputConfig.builder().effort(effort).build());
        if (!fallbacks.isEmpty()) {
            params.putAdditionalHeader("anthropic-beta", FALLBACK_BETA);
            params.putAdditionalBodyProperty("fallbacks", JsonValue.from(fallbacks));
        }
        Message message;
        try {
            message = client.messages().create(params.build());
        } catch (RateLimitException | InternalServerException | AnthropicIoException e) {
            throw new LlmException("Anthropic API temporarily unavailable: " + e.getClass().getSimpleName(), true, e);
        } catch (AnthropicServiceException e) {
            throw new LlmException("Anthropic API returned HTTP " + e.statusCode()
                    + (e.statusCode() == 401 ? " (check ANTHROPIC_API_KEY)" : ""), false, e);
        }
        String stop = message.stopReason().map(Object::toString).orElse("");
        if (stop.equalsIgnoreCase("refusal")) {
            throw new LlmException("Anthropic API declined the request (stop_reason=refusal)", false);
        }
        String text = message.content().stream()
                .flatMap(block -> block.text().stream())
                .map(t -> t.text())
                .collect(Collectors.joining());
        long input = message.usage().inputTokens()
                + message.usage().cacheReadInputTokens().orElse(0L)
                + message.usage().cacheCreationInputTokens().orElse(0L);
        return new LlmCompletion(text, message.model().toString(), (int) input, (int) message.usage().outputTokens());
    }

    static OutputConfig.Effort effort(String value) {
        return switch (value == null ? "high" : value.toLowerCase(Locale.ROOT)) {
            case "low" -> OutputConfig.Effort.LOW;
            case "medium" -> OutputConfig.Effort.MEDIUM;
            case "xhigh" -> OutputConfig.Effort.XHIGH;
            case "max" -> OutputConfig.Effort.MAX;
            default -> OutputConfig.Effort.HIGH;
        };
    }
}
