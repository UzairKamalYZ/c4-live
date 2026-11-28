package io.archlens.domain.prompt;

/**
 * A bounded, redacted slice of one source file shown to the LLM.
 *
 * @param reason why it was chosen (e.g. "controller"), shown to the LLM as context
 */
public record Excerpt(String path, String reason, String content, boolean truncated) {

    public int estimatedTokens() {
        return TokenEstimator.estimate(path) + TokenEstimator.estimate(content) + 12;
    }
}
