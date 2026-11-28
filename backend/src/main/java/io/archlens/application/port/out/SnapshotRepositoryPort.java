package io.archlens.application.port.out;

import io.archlens.domain.history.ModelSnapshot;
import io.archlens.domain.history.SnapshotSummary;
import io.archlens.domain.repo.RepoCoordinates;

import java.util.List;
import java.util.Optional;

/** Stored models per (repository, commit): the SHA cache and the history. */
public interface SnapshotRepositoryPort {

    Optional<ModelSnapshot> find(RepoCoordinates repo, String commitSha);

    /** Most recent snapshot of the repo for a different commit (the baseline for a new analysis). */
    Optional<ModelSnapshot> latestOtherThan(RepoCoordinates repo, String commitSha);

    /** Idempotent: an existing snapshot for the same commit is kept. */
    void save(ModelSnapshot snapshot);

    /** Overwrites the snapshot of the same commit (forced re-analysis). */
    void replace(ModelSnapshot snapshot);

    /** Newest first. */
    List<SnapshotSummary> history(RepoCoordinates repo);
}
