package io.archlens.application.service;

import java.util.List;

/** The LLM did not produce a valid model within the retry/budget limits. */
public class ModelGenerationException extends RuntimeException {

    private final List<String> errors;
    private final int attempts;

    public ModelGenerationException(String message, List<String> errors, int attempts) {
        super(message);
        this.errors = List.copyOf(errors);
        this.attempts = attempts;
    }

    public List<String> errors() {
        return errors;
    }

    public int attempts() {
        return attempts;
    }
}
