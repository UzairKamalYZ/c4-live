package io.archlens.domain.history;

import java.time.Instant;

/** One entry of a repository's history timeline. */
public record SnapshotSummary(String repo, String commitSha, String branch, Instant createdAt, String analysisId,
                              int elements, int relationships, int violations, String provider, String model) {
}
