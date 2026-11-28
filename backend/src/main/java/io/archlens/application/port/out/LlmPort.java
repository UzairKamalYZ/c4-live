package io.archlens.application.port.out;

import java.util.Objects;

/**
 * Provider-neutral text completion. Implementations: Claude CLI, any command-line LLM,
 * Ollama, OpenAI-compatible HTTP APIs, the Anthropic API — or a fake in tests.
 * The core never knows which one is configured.
 */
public interface LlmPort {

    /** Short id for logs/metrics, e.g. "claude-cli", "ollama". */
    String provider();

    /**
     * @throws LlmException if the provider fails; message must not contain credentials
     */
    LlmCompletion complete(LlmRequest request);

    /**
     * @param responseSchema JSON schema the answer must satisfy; providers that support
     *                       constrained output may enforce it, others ignore it (the caller
     *                       validates either way)
     */
    record LlmRequest(String system, String prompt, String responseSchema, int maxOutputTokens) {
        public LlmRequest {
            Objects.requireNonNull(system, "system");
            Objects.requireNonNull(prompt, "prompt");
            if (maxOutputTokens <= 0) throw new IllegalArgumentException("maxOutputTokens must be positive");
        }
    }

    /**
     * Token counts are what the provider reported, or -1 when it reports none
     * (the caller then falls back to estimates).
     */
    record LlmCompletion(String text, String model, int inputTokens, int outputTokens) {
        public LlmCompletion {
            text = text == null ? "" : text;
            model = model == null ? "unknown" : model;
        }
    }

    final class LlmException extends RuntimeException {

        private final boolean retryable;

        public LlmException(String message, boolean retryable) {
            super(message);
            this.retryable = retryable;
        }

        public LlmException(String message, boolean retryable, Throwable cause) {
            super(message, cause);
            this.retryable = retryable;
        }

        /** True for transient failures (timeouts, 429, 5xx) worth one more attempt. */
        public boolean retryable() {
            return retryable;
        }
    }
}
