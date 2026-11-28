package io.archlens.application.port.in;

public interface GitHubWebhookUseCase {

    /** False when no webhook secret is configured: every delivery is then rejected. */
    boolean enabled();

    /** Verifies {@code X-Hub-Signature-256} ("sha256=<hex HMAC of the raw body>") in constant time. */
    boolean signatureValid(byte[] body, String signatureHeader);

    Outcome onPush(PushEvent event);

    record PushEvent(String owner, String repo, String ref, String defaultBranch, String afterSha, boolean deleted) {
    }

    /** @param analysisId set when an analysis was started */
    record Outcome(boolean accepted, String message, String analysisId) {
    }
}
