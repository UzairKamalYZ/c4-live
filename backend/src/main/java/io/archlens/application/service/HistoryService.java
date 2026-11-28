package io.archlens.application.service;

import io.archlens.application.port.in.RepositoryHistoryQuery;
import io.archlens.application.port.out.DiffDiagramPort;
import io.archlens.application.port.out.SnapshotRepositoryPort;
import io.archlens.domain.DomainException;
import io.archlens.domain.diff.DiffGraph;
import io.archlens.domain.diff.GraphDiffer;
import io.archlens.domain.history.ModelSnapshot;
import io.archlens.domain.history.SnapshotSummary;
import io.archlens.domain.model.C4Views;
import io.archlens.domain.model.SourceLinks;
import io.archlens.domain.repo.RepoCoordinates;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/** Repository timeline and architecture diffs between two analysed commits. */
public class HistoryService implements RepositoryHistoryQuery {

    private final SnapshotRepositoryPort snapshots;
    private final DiffDiagramPort diagrams;

    public HistoryService(SnapshotRepositoryPort snapshots, DiffDiagramPort diagrams) {
        this.snapshots = Objects.requireNonNull(snapshots);
        this.diagrams = Objects.requireNonNull(diagrams);
    }

    @Override
    public List<SnapshotSummary> history(String owner, String name) {
        return snapshots.history(new RepoCoordinates(owner, name));
    }

    @Override
    public Optional<DiffResult> diff(String owner, String name, String from, String to) {
        var repo = new RepoCoordinates(owner, name);
        var history = snapshots.history(repo);
        Optional<String> fromSha = resolve(history, from);
        Optional<String> toSha = resolve(history, to);
        if (fromSha.isEmpty() || toSha.isEmpty()) return Optional.empty();
        ModelSnapshot before = snapshots.find(repo, fromSha.get()).orElseThrow();
        ModelSnapshot after = snapshots.find(repo, toSha.get()).orElseThrow();

        var diff = GraphDiffer.diff(before.graph(), after.graph());
        var diffGraph = DiffGraph.of(before.graph(), after.graph(), diff);
        var views = C4Views.of(diffGraph.union());
        var mermaid = diagrams.render(diffGraph, views, SourceLinks.of(after.graph()));
        var diffViews = views.stream()
                .map(v -> new DiffView(v.key(), v.kind(), v.title(), mermaid.get(v.key())))
                .toList();
        return Optional.of(new DiffResult(diff, diffViews));
    }

    /** Full SHA or a unique prefix of ≥ 7 hex chars among analysed commits. */
    static Optional<String> resolve(List<SnapshotSummary> history, String ref) {
        String r = ref == null ? "" : ref.strip().toLowerCase(Locale.ROOT);
        if (!r.matches("[0-9a-f]{7,40}")) {
            throw new DomainException("Commit must be a SHA or a prefix of at least 7 hex characters: " + ref);
        }
        var matches = history.stream().map(SnapshotSummary::commitSha).filter(s -> s.startsWith(r)).distinct().toList();
        if (matches.size() > 1) throw new DomainException("Commit prefix '" + ref + "' is ambiguous");
        return matches.stream().findFirst();
    }
}
