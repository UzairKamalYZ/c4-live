package io.archlens.application.service;

import io.archlens.adapter.out.compiler.MermaidC4Compiler;
import io.archlens.adapter.out.persistence.InMemorySnapshotRepository;
import io.archlens.domain.DomainException;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.history.ModelSnapshot;
import io.archlens.domain.history.SnapshotSummary;
import io.archlens.domain.repo.RepoCoordinates;
import io.archlens.testsupport.GraphEdits;
import io.archlens.testsupport.Graphs;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HistoryAndRateLimitTest {

    static final RepoCoordinates SHOP = new RepoCoordinates("acme", "shop");
    static final String OLD = "1111111111111111111111111111111111111111";

    private final InMemorySnapshotRepository snapshots = new InMemorySnapshotRepository();
    private final HistoryService history = new HistoryService(snapshots, new MermaidC4Compiler());

    private void seed() {
        var now = Graphs.shop();
        var old = GraphEdits.atCommit(GraphEdits.withoutNodes(now, n -> n.id().equals("cache")), OLD,
                Instant.parse("2026-11-01T00:00:00Z"));
        snapshots.save(new ModelSnapshot(SHOP, OLD, "main", Instant.parse("2026-11-01T00:00:00Z"), AnalysisId.newId(), null, old, null));
        snapshots.save(new ModelSnapshot(SHOP, now.commitSha(), "main", Instant.parse("2026-11-28T00:00:00Z"), AnalysisId.newId(),
                null, now, null));
    }

    @Test
    void historyIsNewestFirst() {
        seed();

        assertThat(history.history("ACME", "Shop")).extracting(SnapshotSummary::commitSha)
                .containsExactly(Graphs.shop().commitSha(), OLD);
        assertThat(history.history("acme", "unknown")).isEmpty();
    }

    @Test
    void diffByShaPrefixWithDiagrams() {
        seed();

        var result = history.diff("acme", "shop", "1111111", Graphs.shop().commitSha().substring(0, 10)).orElseThrow();

        assertThat(result.diff().summary().addedNodes()).isEqualTo(1);
        assertThat(result.diff().nodes().getFirst().id()).isEqualTo("cache");
        assertThat(result.views()).extracting(v -> v.key()).startsWith("context", "containers:acme-shop");
        assertThat(result.views().get(1).mermaid()).contains("UpdateElementStyle(cache");
    }

    @Test
    void unknownOrInvalidCommits() {
        seed();

        assertThat(history.diff("acme", "shop", "2222222", OLD)).isEmpty();
        assertThatThrownBy(() -> history.diff("acme", "shop", "main", OLD)).isInstanceOf(DomainException.class);
        assertThat(HistoryService.resolve(List.of(), "abcdef0")).isEmpty();
    }

    @Test
    void ambiguousPrefixIsRejected() {
        var a = new SnapshotSummary("acme/shop", "abcdef0" + "1".repeat(33), "main", Instant.EPOCH, null, 0, 0, 0, null, null);
        var b = new SnapshotSummary("acme/shop", "abcdef0" + "2".repeat(33), "main", Instant.EPOCH, null, 0, 0, 0, null, null);

        assertThatThrownBy(() -> HistoryService.resolve(List.of(a, b), "abcdef0")).hasMessageContaining("ambiguous");
    }

    @Test
    void rateLimitPerClientAndWindow() {
        Map<String, Long> counters = new HashMap<>();
        var clock = Clock.fixed(Instant.parse("2026-11-28T10:00:30Z"), ZoneOffset.UTC);
        var service = new RateLimitService((key, window) -> counters.merge(key, 1L, Long::sum), 2, clock);

        assertThat(service.tryStartAnalysis("1.2.3.4").allowed()).isTrue();
        assertThat(service.tryStartAnalysis("1.2.3.4").allowed()).isTrue();
        var third = service.tryStartAnalysis("1.2.3.4");
        assertThat(third.allowed()).isFalse();
        assertThat(third.retryAfterSeconds()).isEqualTo(30);
        assertThat(service.tryStartAnalysis("5.6.7.8").allowed()).isTrue(); // other client

        var later = new RateLimitService((key, window) -> counters.merge(key, 1L, Long::sum), 2,
                Clock.offset(clock, Duration.ofMinutes(1)));
        assertThat(later.tryStartAnalysis("1.2.3.4").allowed()).isTrue(); // new window
    }

    @Test
    void rateLimitDisabledWithZeroAndFailsOpen() {
        assertThat(new RateLimitService((k, w) -> 99, 0, Clock.systemUTC()).tryStartAnalysis("x").allowed()).isTrue();
        // an unavailable store reports 0 hits (fail open)
        assertThat(new RateLimitService((k, w) -> 0, 1, Clock.systemUTC()).tryStartAnalysis("x").allowed()).isTrue();
    }
}
