package io.archlens.domain.history;

import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.model.C4Graph;
import io.archlens.domain.model.GenerationStats;
import io.archlens.domain.repo.RepoCoordinates;

import java.time.Instant;
import java.util.Objects;

/**
 * The stored result of modelling one commit — the unit of caching (same repo + commit ⇒ no
 * new LLM call) and of history/diff.
 *
 * @param analysisId the analysis that produced it
 */
public record ModelSnapshot(RepoCoordinates repo, String commitSha, String branch, Instant createdAt,
                            AnalysisId analysisId, FactSheet facts, C4Graph graph, GenerationStats stats) {

    public ModelSnapshot {
        Objects.requireNonNull(repo, "repo");
        Objects.requireNonNull(commitSha, "commitSha");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(graph, "graph");
        if (!commitSha.equals(graph.commitSha())) {
            throw new IllegalArgumentException("Snapshot commit and graph commit differ");
        }
    }

    public SnapshotSummary summary() {
        return new SnapshotSummary(repo.toString(), commitSha, branch, createdAt, analysisId == null ? null : analysisId.toString(),
                graph.nodes().size(), graph.edges().size(), graph.violations().size(),
                stats == null ? null : stats.provider(), stats == null ? null : stats.model());
    }
}
