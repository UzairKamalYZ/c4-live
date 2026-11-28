package io.archlens.testsupport;

import io.archlens.domain.model.C4;
import io.archlens.domain.model.C4Graph;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/** Small helpers to derive "earlier commit" graphs from a fixture for diff tests. */
public final class GraphEdits {

    private GraphEdits() {
    }

    public static C4Graph atCommit(C4Graph g, String sha, Instant at) {
        return new C4Graph(g.repo(), sha, at, g.nodes(), g.edges(), g.violations(), g.unknowns());
    }

    public static C4Graph withoutNodes(C4Graph g, Predicate<C4.Node> remove) {
        var removed = g.nodes().stream().filter(remove).map(C4.Node::id).toList();
        return new C4Graph(g.repo(), g.commitSha(), g.generatedAt(),
                g.nodes().stream().filter(remove.negate()).toList(),
                g.edges().stream().filter(e -> !removed.contains(e.from()) && !removed.contains(e.to())).toList(),
                g.violations(), g.unknowns());
    }

    public static C4Graph mapNodes(C4Graph g, UnaryOperator<C4.Node> f) {
        return new C4Graph(g.repo(), g.commitSha(), g.generatedAt(), g.nodes().stream().map(f).toList(), g.edges(),
                g.violations(), g.unknowns());
    }

    public static C4Graph renameId(C4Graph g, String from, String to) {
        var nodes = g.nodes().stream().map(n -> new C4.Node(n.id().equals(from) ? to : n.id(), n.name(), n.level(), n.type(),
                from.equals(n.parent()) ? to : n.parent(), n.tech(), n.description(), n.paths())).toList();
        var edges = g.edges().stream().map(e -> new C4.Edge(e.from().equals(from) ? to : e.from(),
                e.to().equals(from) ? to : e.to(), e.kind(), e.label(), e.evidence())).toList();
        return new C4Graph(g.repo(), g.commitSha(), g.generatedAt(), nodes, edges, g.violations(), g.unknowns());
    }

    public static C4Graph withEdge(C4Graph g, C4.Edge edge) {
        var edges = new ArrayList<>(g.edges());
        edges.add(edge);
        return new C4Graph(g.repo(), g.commitSha(), g.generatedAt(), g.nodes(), edges, g.violations(), g.unknowns());
    }

    public static C4Graph withViolations(C4Graph g, List<C4.Violation> violations) {
        return g.withViolations(violations);
    }
}
