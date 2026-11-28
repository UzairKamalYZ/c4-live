package io.archlens.application.port.in;

import io.archlens.domain.diff.GraphDiff;
import io.archlens.domain.history.SnapshotSummary;
import io.archlens.domain.model.C4View;

import java.util.List;
import java.util.Optional;

public interface RepositoryHistoryQuery {

    /** Snapshots of {@code owner/name}, newest first (empty if never analysed). */
    List<SnapshotSummary> history(String owner, String name);

    /**
     * @param from commit SHA or unique prefix (≥ 7 chars) of an analysed commit
     * @return empty if either commit has no snapshot
     */
    Optional<DiffResult> diff(String owner, String name, String from, String to);

    record DiffView(String key, C4View.Kind kind, String title, String mermaid) {
    }

    record DiffResult(GraphDiff diff, List<DiffView> views) {
    }
}
