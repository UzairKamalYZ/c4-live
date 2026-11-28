package io.archlens.adapter.out.persistence;

import io.archlens.application.port.out.SnapshotRepositoryPort;
import io.archlens.domain.history.ModelSnapshot;
import io.archlens.domain.history.SnapshotSummary;
import io.archlens.domain.repo.RepoCoordinates;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Non-durable snapshot store for tests and offline experiments. */
public class InMemorySnapshotRepository implements SnapshotRepositoryPort {

    private final Map<String, ModelSnapshot> store = new ConcurrentHashMap<>();

    private static String key(RepoCoordinates repo, String sha) {
        return repo.key() + "@" + sha;
    }

    @Override
    public Optional<ModelSnapshot> find(RepoCoordinates repo, String commitSha) {
        return Optional.ofNullable(store.get(key(repo, commitSha)));
    }

    @Override
    public Optional<ModelSnapshot> latestOtherThan(RepoCoordinates repo, String commitSha) {
        return all(repo).stream().filter(s -> !s.commitSha().equals(commitSha)).findFirst();
    }

    @Override
    public void save(ModelSnapshot snapshot) {
        store.putIfAbsent(key(snapshot.repo(), snapshot.commitSha()), snapshot);
    }

    @Override
    public void replace(ModelSnapshot snapshot) {
        store.put(key(snapshot.repo(), snapshot.commitSha()), snapshot);
    }

    @Override
    public List<SnapshotSummary> history(RepoCoordinates repo) {
        return all(repo).stream().map(ModelSnapshot::summary).toList();
    }

    private List<ModelSnapshot> all(RepoCoordinates repo) {
        return store.values().stream().filter(s -> s.repo().key().equals(repo.key()))
                .sorted(Comparator.comparing(ModelSnapshot::createdAt).reversed().thenComparing(ModelSnapshot::commitSha))
                .toList();
    }
}
