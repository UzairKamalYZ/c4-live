package io.archlens.application.service;

import io.archlens.application.port.in.GitHubWebhookUseCase;
import io.archlens.application.port.in.StartAnalysisUseCase;
import io.archlens.application.port.in.StartAnalysisUseCase.StartAnalysisCommand;
import io.archlens.application.port.out.TokenVaultPort;
import io.archlens.domain.DomainException;
import io.archlens.domain.repo.AccessToken;
import io.archlens.domain.repo.RepoCoordinates;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;

/** Push to the default branch ⇒ re-analysis (the SHA cache makes duplicate deliveries free). */
public class WebhookService implements GitHubWebhookUseCase {

    private static final System.Logger LOG = System.getLogger(WebhookService.class.getName());

    private final String secret;
    private final StartAnalysisUseCase analyses;
    private final TokenVaultPort tokens;

    public WebhookService(String secret, StartAnalysisUseCase analyses, TokenVaultPort tokens) {
        this.secret = secret == null ? "" : secret;
        this.analyses = Objects.requireNonNull(analyses);
        this.tokens = Objects.requireNonNull(tokens);
    }

    @Override
    public boolean enabled() {
        return !secret.isBlank();
    }

    @Override
    public boolean signatureValid(byte[] body, String header) {
        if (!enabled() || body == null || header == null || !header.startsWith("sha256=")) return false;
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] expected = mac.doFinal(body);
            byte[] given;
            try {
                given = HexFormat.of().parseHex(header.substring("sha256=".length()));
            } catch (IllegalArgumentException e) {
                return false;
            }
            return MessageDigest.isEqual(expected, given);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC unavailable", e);
        }
    }

    @Override
    public Outcome onPush(PushEvent event) {
        if (event.deleted()) return new Outcome(false, "Branch deletion ignored", null);
        if (event.defaultBranch() == null || !("refs/heads/" + event.defaultBranch()).equals(event.ref())) {
            return new Outcome(false, "Push to " + event.ref() + " ignored; only the default branch is analysed", null);
        }
        RepoCoordinates repo;
        try {
            repo = new RepoCoordinates(event.owner(), event.repo());
        } catch (DomainException | NullPointerException e) {
            return new Outcome(false, "Invalid repository in payload", null);
        }
        AccessToken token = tokens.find(repo).orElse(AccessToken.none());
        var id = analyses.start(new StartAnalysisCommand(repo.htmlUrl(), token));
        LOG.log(System.Logger.Level.INFO, "Webhook push to {0} ({1}): analysis {2} started",
                repo, event.afterSha() == null ? "?" : event.afterSha(), id);
        return new Outcome(true, "Analysis started", id.toString());
    }
}
