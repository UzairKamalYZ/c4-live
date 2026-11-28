package io.archlens.adapter.out.persistence;

import io.archlens.adapter.out.analysis.DefaultExtractors;
import io.archlens.adapter.out.cache.RedisRateLimiter;
import io.archlens.adapter.out.compiler.DefaultCompilers;
import io.archlens.application.service.ModelCompilationService;
import io.archlens.application.service.StaticAnalysisService;
import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.analysis.AnalysisStage;
import io.archlens.domain.analysis.AnalysisStatus;
import io.archlens.domain.history.ModelSnapshot;
import io.archlens.domain.history.SnapshotSummary;
import io.archlens.domain.model.C4Graph;
import io.archlens.domain.model.ExportFormat;
import io.archlens.domain.model.GenerationStats;
import io.archlens.domain.repo.RepoCoordinates;
import io.archlens.testsupport.GraphEdits;
import io.archlens.testsupport.Graphs;
import io.archlens.testsupport.SampleRepos;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** JDBC adapters against real Postgres (with our Flyway migrations) and the Redis rate limiter. */
@Testcontainers(disabledWithoutDocker = true)
class PersistenceIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static JdbcSnapshotRepository snapshots;
    static JdbcAnalysisRepository analyses;
    static final RepoCoordinates SHOP = new RepoCoordinates("acme", "shop");
    static final Instant T = Instant.parse("2026-11-28T10:00:00Z");

    @BeforeAll
    static void migrate() {
        var ds = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        var jdbc = new JdbcTemplate(ds);
        snapshots = new JdbcSnapshotRepository(jdbc);
        analyses = new JdbcAnalysisRepository(jdbc, snapshots);
    }

    private static ModelSnapshot shopSnapshot(RepoCoordinates repo, String sha, Instant at, boolean withFacts) {
        var facts = withFacts ? new StaticAnalysisService(DefaultExtractors.all(new com.fasterxml.jackson.databind.ObjectMapper()))
                .analyze(SampleRepos.snapshot("shop")) : null;
        var base = GraphEdits.atCommit(Graphs.shop(), sha, at);
        var graph = new C4Graph(repo.toString(), sha, at, base.nodes(), base.edges(), base.violations(), base.unknowns());
        var stats = new GenerationStats("claude-cli", "claude-opus-5-5", 1, 7533, 12325, 3983, 15);
        return new ModelSnapshot(repo, sha, "main", at, AnalysisId.newId(), facts, graph, stats);
    }

    @Test
    void snapshotRoundTripsGraphFactsAndStats() {
        var saved = shopSnapshot(SHOP, SampleRepos.SHA, T, true);
        snapshots.save(saved);
        snapshots.save(shopSnapshot(SHOP, SampleRepos.SHA, T.plusSeconds(60), false)); // idempotent: first one wins

        var loaded = snapshots.find(new RepoCoordinates("ACME", "Shop"), SampleRepos.SHA).orElseThrow();

        assertThat(loaded.graph()).isEqualTo(saved.graph());
        assertThat(loaded.facts()).isEqualTo(saved.facts());
        assertThat(loaded.stats()).isEqualTo(saved.stats());
        assertThat(loaded.createdAt()).isEqualTo(T);
        assertThat(loaded.analysisId()).isEqualTo(saved.analysisId());
        assertThat(snapshots.find(SHOP, "f".repeat(40))).isEmpty();
    }

    @Test
    void historyNewestFirstAndBaselineLookup() {
        String a = "a".repeat(40), b = "b".repeat(40);
        var repo = new RepoCoordinates("acme", "history");
        snapshots.save(shopSnapshot(repo, a, T.minus(2, ChronoUnit.DAYS), false));
        snapshots.save(shopSnapshot(repo, b, T.minus(1, ChronoUnit.DAYS), false));

        var history = snapshots.history(repo);

        assertThat(history).extracting(SnapshotSummary::commitSha).containsExactly(b, a);
        assertThat(history.getFirst().elements()).isEqualTo(Graphs.shop().nodes().size());
        assertThat(history.getFirst().provider()).isEqualTo("claude-cli");
        assertThat(snapshots.latestOtherThan(repo, b).orElseThrow().commitSha()).isEqualTo(a);
        assertThat(snapshots.latestOtherThan(repo, "c".repeat(40)).orElseThrow().commitSha()).isEqualTo(b);
    }

    @Test
    void analysisLifecycleIsDurableAndCompletedOnesAreRehydrated() {
        var repo = new RepoCoordinates("acme", "durable");
        var snapshot = shopSnapshot(repo, SampleRepos.SHA, T, true);
        snapshots.save(snapshot);
        var a = Analysis.queue(repo, T);
        analyses.save(a);
        assertThat(analyses.findById(a.id()).orElseThrow().status()).isEqualTo(AnalysisStatus.QUEUED);

        a.enterStage(AnalysisStage.INGEST);
        a.pinCommit(SampleRepos.SHA);
        a.markFromCache();
        for (var stage : List.of(AnalysisStage.ANALYZE, AnalysisStage.LLM, AnalysisStage.VALIDATE, AnalysisStage.COMPILE)) {
            a.enterStage(stage);
        }
        a.attachModel(snapshot.graph(), snapshot.stats());
        a.attachArtifacts(new ModelCompilationService(DefaultCompilers.all()).compile(snapshot.graph(), snapshot.facts(), snapshot.stats()));
        a.complete(T.plusSeconds(3));
        analyses.save(a);

        var loaded = analyses.findById(a.id()).orElseThrow();
        assertThat(loaded.status()).isEqualTo(AnalysisStatus.COMPLETED);
        assertThat(loaded.currentStage()).contains(AnalysisStage.COMPILE);
        assertThat(loaded.fromCache()).isTrue();
        assertThat(loaded.finishedAt()).contains(T.plusSeconds(3));
        assertThat(loaded.graph()).contains(snapshot.graph());
        assertThat(loaded.facts()).isPresent();
        assertThat(loaded.generationStats()).contains(snapshot.stats());
        assertThat(loaded.artifacts().orElseThrow().document(ExportFormat.MARKDOWN)).hasValueSatisfying(md ->
                assertThat(md).startsWith("# Architecture of acme/durable"));
        assertThat(loaded.artifacts().orElseThrow().mermaidView("context")).isPresent();
    }

    @Test
    void failedAnalysisKeepsReasonButNoModel() {
        var a = Analysis.queue(SHOP, T);
        a.enterStage(AnalysisStage.INGEST);
        a.fail("Repository not found", T.plusSeconds(1));
        analyses.save(a);

        var loaded = analyses.findById(a.id()).orElseThrow();
        assertThat(loaded.status()).isEqualTo(AnalysisStatus.FAILED);
        assertThat(loaded.failureReason()).contains("Repository not found");
        assertThat(loaded.graph()).isEmpty();
        assertThat(analyses.findById(AnalysisId.newId())).isEmpty();
    }

    @Test
    void redisRateLimiterCountsPerKeyExpiresAndFailsOpen() throws Exception {
        var factory = new LettuceConnectionFactory(REDIS.getHost(), REDIS.getMappedPort(6379));
        factory.afterPropertiesSet();
        var limiter = new RedisRateLimiter(new StringRedisTemplate(factory));

        assertThat(limiter.hit("k1", Duration.ofMillis(300))).isEqualTo(1);
        assertThat(limiter.hit("k1", Duration.ofMillis(300))).isEqualTo(2);
        assertThat(limiter.hit("k2", Duration.ofMillis(300))).isEqualTo(1);
        Thread.sleep(500);
        assertThat(limiter.hit("k1", Duration.ofMillis(300))).isEqualTo(1); // window expired
        factory.destroy();

        var dead = new LettuceConnectionFactory("127.0.0.1", 1);
        dead.afterPropertiesSet();
        assertThat(new RedisRateLimiter(new StringRedisTemplate(dead)).hit("k", Duration.ofSeconds(1))).isZero();
        dead.destroy();
    }

    @Test
    void tokenVaultStoresOnlyCiphertextAndRoundTrips() {
        var ds = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        var jdbc = new JdbcTemplate(ds);
        var key = java.util.Base64.getEncoder().encodeToString(new byte[32]);
        var vault = new JdbcTokenVault(jdbc, new AesGcmTokenCipher(key), java.time.Clock.systemUTC());
        var repo = new RepoCoordinates("acme", "private");

        vault.store(repo, io.archlens.domain.repo.AccessToken.of("ghp_very_secret_token"));

        String stored = jdbc.queryForObject("select encrypted_token from repository where repo_key = 'acme/private'", String.class);
        assertThat(stored).startsWith("v1:").doesNotContain("ghp_very_secret_token");
        assertThat(vault.find(repo).orElseThrow().reveal()).contains("ghp_very_secret_token");
        assertThat(vault.find(new RepoCoordinates("acme", "other"))).isEmpty();

        // a different key cannot read it (and does not fail the caller)
        var otherKey = java.util.Base64.getEncoder().encodeToString(new byte[32]).replace('A', 'B');
        assertThat(new JdbcTokenVault(jdbc, new AesGcmTokenCipher(otherKey), java.time.Clock.systemUTC()).find(repo)).isEmpty();

        // without a key nothing is stored or returned
        var disabled = new JdbcTokenVault(jdbc, null, java.time.Clock.systemUTC());
        disabled.store(new RepoCoordinates("acme", "plain"), io.archlens.domain.repo.AccessToken.of("ghp_x"));
        assertThat(jdbc.queryForList("select encrypted_token from repository where repo_key = 'acme/plain'", String.class)).isEmpty();
        assertThat(disabled.find(repo)).isEmpty();
    }
}
