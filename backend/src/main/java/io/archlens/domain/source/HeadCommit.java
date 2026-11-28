package io.archlens.domain.source;

import java.util.Objects;

/** Head of the default branch: resolved cheaply before deciding whether a full ingest is needed. */
public record HeadCommit(String defaultBranch, String commitSha) {

    public HeadCommit {
        Objects.requireNonNull(defaultBranch, "defaultBranch");
        if (commitSha == null || !commitSha.matches("[0-9a-f]{40}")) {
            throw new IllegalArgumentException("commitSha must be 40 lowercase hex characters");
        }
    }
}
