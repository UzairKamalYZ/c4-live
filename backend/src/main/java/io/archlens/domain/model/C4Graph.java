package io.archlens.domain.model;

import io.archlens.domain.model.C4.Edge;
import io.archlens.domain.model.C4.Level;
import io.archlens.domain.model.C4.Node;
import io.archlens.domain.model.C4.Violation;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** The validated architecture model for one (repo, commitSha). Shape matches the public JSON schema. */
public record C4Graph(
        String repo,
        String commitSha,
        Instant generatedAt,
        List<Node> nodes,
        List<Edge> edges,
        List<Violation> violations,
        List<String> unknowns) {

    public C4Graph {
        Objects.requireNonNull(repo, "repo");
        Objects.requireNonNull(commitSha, "commitSha");
        Objects.requireNonNull(generatedAt, "generatedAt");
        nodes = List.copyOf(nodes);
        edges = List.copyOf(edges);
        violations = List.copyOf(violations);
        unknowns = List.copyOf(unknowns);
    }

    public Optional<Node> node(String id) {
        return nodes.stream().filter(n -> n.id().equals(id)).findFirst();
    }

    public List<Node> nodesAt(Level level) {
        return nodes.stream().filter(n -> n.level() == level).toList();
    }

    public C4Graph withViolations(List<Violation> newViolations) {
        return new C4Graph(repo, commitSha, generatedAt, nodes, edges, newViolations, unknowns);
    }
}
