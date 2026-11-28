package io.archlens.application.port.out;

import io.archlens.domain.repo.AccessToken;
import io.archlens.domain.repo.RepoCoordinates;
import io.archlens.domain.source.HeadCommit;
import io.archlens.domain.source.IngestLimits;
import io.archlens.domain.source.SourceSnapshot;

/** Ingest: reads a repository at the head of its default branch. No LLM involved. */
public interface SourceRepositoryPort {

    /**
     * Cheap: default branch and its head commit (lets callers skip a full ingest for cached commits).
     *
     * @throws SourceAccessException if the repository cannot be read
     */
    HeadCommit resolveHead(RepoCoordinates repo, AccessToken token);

    /**
     * Tree and selected file contents at {@code head}.
     *
     * @throws SourceAccessException if the repository cannot be read
     */
    SourceSnapshot fetch(RepoCoordinates repo, AccessToken token, IngestLimits limits, HeadCommit head);

    default SourceSnapshot fetch(RepoCoordinates repo, AccessToken token, IngestLimits limits) {
        return fetch(repo, token, limits, resolveHead(repo, token));
    }

    enum Failure { NOT_FOUND, UNAUTHORIZED, RATE_LIMITED, UNAVAILABLE }

    /** Messages are user-facing and must never contain tokens. */
    final class SourceAccessException extends RuntimeException {

        private final Failure failure;

        public SourceAccessException(Failure failure, String message) {
            super(message);
            this.failure = failure;
        }

        public Failure failure() {
            return failure;
        }
    }
}
