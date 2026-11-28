package io.archlens.application.service;

import io.archlens.application.port.in.GitHubWebhookUseCase.PushEvent;
import io.archlens.application.port.in.StartAnalysisUseCase;
import io.archlens.application.port.out.TokenVaultPort;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.repo.AccessToken;
import io.archlens.domain.repo.RepoCoordinates;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class WebhookServiceTest {

    private final List<StartAnalysisUseCase.StartAnalysisCommand> started = new ArrayList<>();
    private final StartAnalysisUseCase analyses = c -> {
        started.add(c);
        return AnalysisId.newId();
    };
    private final TokenVaultPort vault = new TokenVaultPort() {
        public void store(RepoCoordinates repo, AccessToken token) { }
        public Optional<AccessToken> find(RepoCoordinates repo) {
            return repo.key().equals("acme/private") ? Optional.of(AccessToken.of("ghp_stored")) : Optional.empty();
        }
    };
    private final WebhookService service = new WebhookService("s3cret", analyses, vault);

    static String sign(String secret, byte[] body) throws Exception {
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));
    }

    @Test
    void verifiesSignatures() throws Exception {
        byte[] body = "{\"zen\":\"x\"}".getBytes(StandardCharsets.UTF_8);

        assertThat(service.signatureValid(body, sign("s3cret", body))).isTrue();
        assertThat(service.signatureValid(body, sign("other", body))).isFalse();
        assertThat(service.signatureValid("{}".getBytes(), sign("s3cret", body))).isFalse();
        assertThat(service.signatureValid(body, "sha1=abc")).isFalse();
        assertThat(service.signatureValid(body, "sha256=zz")).isFalse();
        assertThat(service.signatureValid(body, null)).isFalse();
    }

    @Test
    void disabledWithoutSecret() throws Exception {
        var disabled = new WebhookService("", analyses, vault);
        byte[] body = "{}".getBytes();

        assertThat(disabled.enabled()).isFalse();
        assertThat(disabled.signatureValid(body, sign("anything", body))).isFalse();
    }

    @Test
    void pushToDefaultBranchStartsAnalysisWithStoredToken() {
        var outcome = service.onPush(new PushEvent("acme", "private", "refs/heads/main", "main", "abc", false));

        assertThat(outcome.accepted()).isTrue();
        assertThat(outcome.analysisId()).isNotBlank();
        assertThat(started).singleElement().satisfies(c -> {
            assertThat(c.repoUrl()).isEqualTo("https://github.com/acme/private");
            assertThat(c.token().reveal()).contains("ghp_stored");
            assertThat(c.force()).isFalse();
        });
    }

    @Test
    void ignoresOtherBranchesDeletionsAndBadRepos() {
        assertThat(service.onPush(new PushEvent("acme", "shop", "refs/heads/feature", "main", "abc", false)).accepted()).isFalse();
        assertThat(service.onPush(new PushEvent("acme", "shop", "refs/heads/main", "main", "000", true)).accepted()).isFalse();
        assertThat(service.onPush(new PushEvent("acme", "shop", "refs/tags/v1", "main", "abc", false)).accepted()).isFalse();
        assertThat(service.onPush(new PushEvent("../x", "shop", "refs/heads/main", "main", "abc", false)).accepted()).isFalse();
        assertThat(service.onPush(new PushEvent("acme", "shop", "refs/heads/main", null, "abc", false)).accepted()).isFalse();
        assertThat(started).isEmpty();
    }

    @Test
    void publicRepoWithoutStoredTokenUsesNone() {
        service.onPush(new PushEvent("acme", "shop", "refs/heads/main", "main", "abc", false));

        assertThat(started.getFirst().token().isPresent()).isFalse();
    }
}
