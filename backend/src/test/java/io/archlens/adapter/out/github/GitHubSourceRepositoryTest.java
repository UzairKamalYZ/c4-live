package io.archlens.adapter.out.github;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.application.port.out.SourceRepositoryPort.Failure;
import io.archlens.application.port.out.SourceRepositoryPort.SourceAccessException;
import io.archlens.domain.repo.AccessToken;
import io.archlens.domain.repo.RepoCoordinates;
import io.archlens.domain.source.IngestLimits;
import io.archlens.testsupport.FakeGitHubServer;
import io.archlens.testsupport.SampleRepos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.net.http.HttpClient;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GitHubSourceRepositoryTest {

    private static final RepoCoordinates SHOP = new RepoCoordinates("acme", "shop");

    private FakeGitHubServer github;

    @BeforeEach
    void start() throws Exception {
        github = new FakeGitHubServer("acme", "shop", "shop");
    }

    @AfterEach
    void stop() {
        github.close();
    }

    private GitHubSourceRepository adapter(AccessToken fallback) {
        return new GitHubSourceRepository(HttpClient.newHttpClient(), new ObjectMapper(), github.baseUri(), fallback,
                4, Duration.ofSeconds(5));
    }

    @Test
    void ingestsDefaultBranchHeadTreeAndSelectedFiles() {
        var snapshot = adapter(AccessToken.none()).fetch(SHOP, AccessToken.none(), IngestLimits.defaults());

        assertThat(snapshot.defaultBranch()).isEqualTo("main");
        assertThat(snapshot.commitSha()).isEqualTo(SampleRepos.SHA);
        assertThat(snapshot.treeTruncated()).isFalse();
        assertThat(snapshot.tree()).hasSameSizeAs(SampleRepos.tree("shop"));
        // identical to what the fixture loader selects from disk
        assertThat(snapshot.files()).isEqualTo(SampleRepos.snapshot("shop").files());
        assertThat(github.requests()).noneMatch(r -> r.contains("node_modules") && r.contains("/contents/"));
    }

    @Test
    void walksDirectoriesWhenRecursiveTreeIsTruncated() {
        github.truncateRecursiveTree();

        var snapshot = adapter(AccessToken.none()).fetch(SHOP, AccessToken.none(), IngestLimits.defaults());

        assertThat(snapshot.treeTruncated()).isFalse();
        assertThat(snapshot.files().keySet()).contains("order-service/src/main/java/com/acme/order/api/OrderController.java");
        // node_modules is excluded from the walk entirely
        assertThat(snapshot.tree()).noneMatch(e -> e.path().startsWith("node_modules/"));
    }

    @Test
    void reportsTruncationWhenTreeRequestBudgetIsExhausted() {
        github.truncateRecursiveTree();

        var snapshot = adapter(AccessToken.none()).fetch(SHOP, AccessToken.none(), new IngestLimits(400, 200_000, 8_000_000, 2));

        assertThat(snapshot.treeTruncated()).isTrue();
        assertThat(snapshot.tree()).isNotEmpty();
    }

    @Test
    void respectsFileLimits() {
        var snapshot = adapter(AccessToken.none()).fetch(SHOP, AccessToken.none(), new IngestLimits(3, 200_000, 8_000_000, 0));

        assertThat(snapshot.files()).hasSize(3).containsKey("pom.xml");
        assertThat(snapshot.skippedFiles()).isNotEmpty();
    }

    @Test
    void sendsUserTokenAndPrefersItOverFallback() {
        github.requireToken("user-token");

        var snapshot = adapter(AccessToken.of("server-token")).fetch(SHOP, AccessToken.of("user-token"), IngestLimits.defaults());

        assertThat(snapshot.files()).isNotEmpty();
        assertThat(github.authorizationHeaders()).allMatch("Bearer user-token"::equals);
    }

    @Test
    void usesFallbackTokenWhenUserGivesNone() {
        github.requireToken("server-token");

        adapter(AccessToken.of("server-token")).fetch(SHOP, AccessToken.none(), IngestLimits.defaults());

        assertThat(github.authorizationHeaders()).allMatch("Bearer server-token"::equals);
    }

    @Test
    void privateRepoWithoutTokenIsNotFound() {
        github.requireToken("secret-token");

        assertThatThrownBy(() -> adapter(AccessToken.none()).fetch(SHOP, AccessToken.none(), IngestLimits.defaults()))
                .isInstanceOfSatisfying(SourceAccessException.class, e -> assertThat(e.failure()).isEqualTo(Failure.NOT_FOUND));
    }

    @ParameterizedTest
    @CsvSource({"401, UNAUTHORIZED", "403, RATE_LIMITED", "409, NOT_FOUND", "429, RATE_LIMITED", "451, UNAUTHORIZED",
            "500, UNAVAILABLE"})
    void mapsHttpFailures(int status, Failure expected) {
        github.failWith(status);

        assertThatThrownBy(() -> adapter(AccessToken.none()).fetch(SHOP, AccessToken.of("ghp_leaky"), IngestLimits.defaults()))
                .isInstanceOfSatisfying(SourceAccessException.class, e -> {
                    assertThat(e.failure()).isEqualTo(expected);
                    assertThat(e.getMessage()).doesNotContain("ghp_leaky");
                });
    }

    @Test
    void rateLimitMessageIncludesResetTime() {
        github.failWith(403);

        assertThatThrownBy(() -> adapter(AccessToken.none()).fetch(SHOP, AccessToken.none(), IngestLimits.defaults()))
                .hasMessageContaining("2026-01-01T00:00:00Z");
    }

    @Test
    void unreachableGitHubIsUnavailable() {
        github.close();

        assertThatThrownBy(() -> adapter(AccessToken.none()).fetch(SHOP, AccessToken.none(), IngestLimits.defaults()))
                .isInstanceOfSatisfying(SourceAccessException.class, e -> assertThat(e.failure()).isEqualTo(Failure.UNAVAILABLE));
    }

    @Test
    void emptyRepositoryIsExplained() {
        github.failWith(409);

        assertThatThrownBy(() -> adapter(AccessToken.none()).fetch(SHOP, AccessToken.none(), IngestLimits.defaults()))
                .hasMessageStartingWith("Repository is empty: it has no commits yet");
    }
}
