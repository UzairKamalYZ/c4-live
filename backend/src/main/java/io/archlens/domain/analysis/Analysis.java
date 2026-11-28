package io.archlens.domain.analysis;

import io.archlens.domain.DomainException;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.model.C4Graph;
import io.archlens.domain.model.GenerationStats;
import io.archlens.domain.model.ModelArtifacts;
import io.archlens.domain.repo.RepoCoordinates;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Aggregate root for a single analysis run of a repository. Enforces the lifecycle
 * QUEUED → RUNNING (stage by stage, in order) → COMPLETED | FAILED.
 */
public final class Analysis {

    private final AnalysisId id;
    private final RepoCoordinates repo;
    private final Instant createdAt;
    // volatile: written by the pipeline thread, read by API requests
    private volatile AnalysisStatus status;
    private volatile AnalysisStage currentStage;
    private volatile String commitSha;
    private volatile String failureReason;
    private volatile Instant finishedAt;
    private volatile FactSheet facts;
    private volatile C4Graph graph;
    private volatile GenerationStats generationStats;
    private volatile ModelArtifacts artifacts;
    private volatile boolean fromCache;

    private Analysis(AnalysisId id, RepoCoordinates repo, Instant createdAt) {
        this.id = Objects.requireNonNull(id);
        this.repo = Objects.requireNonNull(repo);
        this.createdAt = Objects.requireNonNull(createdAt);
        this.status = AnalysisStatus.QUEUED;
    }

    public static Analysis queue(RepoCoordinates repo, Instant now) {
        return new Analysis(AnalysisId.newId(), repo, now);
    }

    /** Rehydrates a stored analysis (persistence adapters only); no lifecycle checks are re-run. */
    public static Analysis restore(AnalysisId id, RepoCoordinates repo, Instant createdAt, AnalysisStatus status,
                                   AnalysisStage stage, String commitSha, String failureReason, Instant finishedAt,
                                   boolean fromCache, FactSheet facts, C4Graph graph, GenerationStats stats,
                                   ModelArtifacts artifacts) {
        var a = new Analysis(id, repo, createdAt);
        a.status = Objects.requireNonNull(status);
        a.currentStage = stage;
        a.commitSha = commitSha;
        a.failureReason = failureReason;
        a.finishedAt = finishedAt;
        a.fromCache = fromCache;
        a.facts = facts;
        a.graph = graph;
        a.generationStats = stats;
        a.artifacts = artifacts;
        return a;
    }

    /** The model was reused from an earlier analysis of the same commit (no LLM call). */
    public void markFromCache() {
        requireNotTerminal();
        this.fromCache = true;
    }

    public void enterStage(AnalysisStage stage) {
        requireNotTerminal();
        if (currentStage != null && stage.ordinal() <= currentStage.ordinal()) {
            throw new DomainException("Stage " + stage + " cannot follow " + currentStage);
        }
        status = AnalysisStatus.RUNNING;
        currentStage = stage;
    }

    public void pinCommit(String sha) {
        if (sha == null || !sha.matches("[0-9a-f]{40}")) {
            throw new DomainException("Commit SHA must be 40 lowercase hex characters");
        }
        this.commitSha = sha;
    }

    public void attachFacts(FactSheet facts) {
        requireNotTerminal();
        if (commitSha == null || !commitSha.equals(facts.commitSha())) {
            throw new DomainException("Fact sheet commit does not match the pinned commit");
        }
        this.facts = facts;
    }

    public void attachModel(C4Graph graph, GenerationStats stats) {
        requireNotTerminal();
        if (!graph.commitSha().equals(commitSha)) {
            throw new DomainException("Model commit does not match the pinned commit");
        }
        this.graph = graph;
        this.generationStats = stats;
    }

    public void attachArtifacts(ModelArtifacts artifacts) {
        requireNotTerminal();
        if (graph == null) throw new DomainException("Cannot attach compiled output before the model");
        this.artifacts = artifacts;
    }

    public void complete(Instant now) {
        requireNotTerminal();
        if (currentStage != AnalysisStage.COMPILE) {
            throw new DomainException("Analysis can only complete after the " + AnalysisStage.COMPILE + " stage");
        }
        if (graph == null || artifacts == null) {
            throw new DomainException("Analysis cannot complete without a model and compiled output");
        }
        status = AnalysisStatus.COMPLETED;
        finishedAt = now;
    }

    public void fail(String reason, Instant now) {
        requireNotTerminal();
        status = AnalysisStatus.FAILED;
        failureReason = reason;
        finishedAt = now;
    }

    private void requireNotTerminal() {
        if (status.isTerminal()) {
            throw new DomainException("Analysis " + id + " is already " + status);
        }
    }

    public AnalysisId id() { return id; }
    public RepoCoordinates repo() { return repo; }
    public Instant createdAt() { return createdAt; }
    public AnalysisStatus status() { return status; }
    public Optional<AnalysisStage> currentStage() { return Optional.ofNullable(currentStage); }
    public Optional<String> commitSha() { return Optional.ofNullable(commitSha); }
    public Optional<String> failureReason() { return Optional.ofNullable(failureReason); }
    public Optional<Instant> finishedAt() { return Optional.ofNullable(finishedAt); }
    public Optional<FactSheet> facts() { return Optional.ofNullable(facts); }
    public Optional<C4Graph> graph() { return Optional.ofNullable(graph); }
    public Optional<GenerationStats> generationStats() { return Optional.ofNullable(generationStats); }
    public Optional<ModelArtifacts> artifacts() { return Optional.ofNullable(artifacts); }
    public boolean fromCache() { return fromCache; }
}
