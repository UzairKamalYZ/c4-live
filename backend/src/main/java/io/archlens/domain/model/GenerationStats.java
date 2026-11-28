package io.archlens.domain.model;

/**
 * How a model was produced, for cost tracking and the UI.
 *
 * @param attempts              LLM calls made (1 = valid first time)
 * @param estimatedInputTokens  our pre-call estimate summed over attempts
 * @param inputTokens           provider-reported input tokens summed (or estimate when not reported)
 * @param outputTokens          provider-reported output tokens summed (or estimate when not reported)
 * @param excerpts              number of source excerpts sent
 */
public record GenerationStats(String provider, String model, int attempts, int estimatedInputTokens,
                              int inputTokens, int outputTokens, int excerpts) {
}
