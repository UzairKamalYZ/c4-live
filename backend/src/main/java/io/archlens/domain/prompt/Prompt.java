package io.archlens.domain.prompt;

/** A provider-neutral prompt: one system message, one user message. */
public record Prompt(String system, String user) {

    public int estimatedTokens() {
        return TokenEstimator.estimate(system) + TokenEstimator.estimate(user);
    }
}
