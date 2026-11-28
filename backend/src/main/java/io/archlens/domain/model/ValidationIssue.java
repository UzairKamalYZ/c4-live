package io.archlens.domain.model;

/**
 * A problem found in an LLM-produced model. Messages are written to be fed back to the LLM
 * verbatim in the repair prompt, so they name the offending id/path and the rule.
 */
public record ValidationIssue(String code, String message) {

    @Override
    public String toString() {
        return code + ": " + message;
    }
}
