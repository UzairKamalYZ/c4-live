package io.archlens.domain.prompt;

/**
 * Cost guard-rails for one analysis.
 *
 * @param maxInputTokens     estimated prompt size allowed per call (system + user)
 * @param maxOutputTokens    output cap passed to the provider
 * @param maxTotalTokens     estimated input+output across all attempts (initial + repairs)
 * @param excerptTokenBudget share of the input reserved for source excerpts
 * @param maxRepairAttempts  retries after a failed validation (spec: 2)
 */
public record LlmBudget(int maxInputTokens, int maxOutputTokens, int maxTotalTokens, int excerptTokenBudget,
                        int maxRepairAttempts) {

    public LlmBudget {
        if (maxInputTokens <= 0 || maxOutputTokens <= 0 || maxTotalTokens <= 0 || excerptTokenBudget < 0
                || maxRepairAttempts < 0) {
            throw new IllegalArgumentException("Invalid LLM budget");
        }
    }

    public static LlmBudget defaults() {
        return new LlmBudget(60_000, 8_000, 250_000, 20_000, 2);
    }
}
