package io.archlens.domain.analysis;

import io.archlens.domain.DomainException;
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
    private AnalysisStatus status;
    private AnalysisStage currentStage;
    private String commitSha;
    private String failureReason;
    private Instant finishedAt;

    private Analysis(AnalysisId id, RepoCoordinates repo, Instant createdAt) {
        this.id = Objects.requireNonNull(id);
        this.repo = Objects.requireNonNull(repo);
        this.createdAt = Objects.requireNonNull(createdAt);
        this.status = AnalysisStatus.QUEUED;
    }

    public static Analysis queue(RepoCoordinates repo, Instant now) {
        return new Analysis(AnalysisId.newId(), repo, now);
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

    public void complete(Instant now) {
        requireNotTerminal();
        if (currentStage != AnalysisStage.COMPILE) {
            throw new DomainException("Analysis can only complete after the " + AnalysisStage.COMPILE + " stage");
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
}
