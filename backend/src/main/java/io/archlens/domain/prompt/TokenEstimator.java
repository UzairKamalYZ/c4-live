package io.archlens.domain.prompt;

/**
 * Provider-independent, deliberately conservative token estimate (~3.5 chars per token,
 * rounded up). Used for budgeting before any LLM call; providers report real usage after.
 */
public final class TokenEstimator {

    private static final double CHARS_PER_TOKEN = 3.5;

    private TokenEstimator() {
    }

    public static int estimate(String text) {
        if (text == null || text.isEmpty()) return 0;
        return (int) Math.ceil(text.length() / CHARS_PER_TOKEN);
    }

    /** Largest number of characters that fits in {@code tokens}. */
    public static int charsFor(int tokens) {
        return (int) Math.floor(Math.max(0, tokens) * CHARS_PER_TOKEN);
    }
}
