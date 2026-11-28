package io.archlens.domain.model;

import io.archlens.domain.model.C4.Edge;
import io.archlens.domain.model.C4.Node;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;

/** What the LLM returns: nodes, edges and open questions. Repo, commit and time are added by us. */
public record C4Draft(List<Node> nodes, List<Edge> edges, List<String> unknowns) {

    public C4Draft {
        nodes = nodes == null ? List.of() : List.copyOf(nodes);
        edges = edges == null ? List.of() : List.copyOf(edges);
        unknowns = unknowns == null ? List.of() : List.copyOf(unknowns);
    }

    /**
     * Deterministic clean-up that never changes meaning: merges duplicate edges
     * (same from/to/kind) and de-duplicates paths. Applied before validation.
     */
    public C4Draft normalized() {
        var cleanNodes = nodes.stream()
                .map(n -> new Node(n.id(), n.name().strip(), n.level(), n.type(), n.parent(), n.tech().strip(),
                        n.description().strip(), distinct(n.paths())))
                .toList();
        var merged = new LinkedHashMap<String, Edge>();
        for (Edge e : edges) {
            String key = e.from() + "|" + e.to() + "|" + e.kind();
            merged.merge(key, new Edge(e.from(), e.to(), e.kind(), e.label().strip(), distinct(e.evidence())),
                    (a, b) -> new Edge(a.from(), a.to(), a.kind(), a.label().isEmpty() ? b.label() : a.label(),
                            distinct(concat(a.evidence(), b.evidence()))));
        }
        return new C4Draft(cleanNodes, List.copyOf(merged.values()), distinct(unknowns));
    }

    public C4Graph toGraph(String repo, String commitSha, Instant generatedAt) {
        return new C4Graph(repo, commitSha, generatedAt, nodes, edges, List.of(), unknowns);
    }

    private static List<String> distinct(List<String> values) {
        return List.copyOf(new LinkedHashSet<>(values.stream().map(String::strip).filter(s -> !s.isEmpty()).toList()));
    }

    private static List<String> concat(List<String> a, List<String> b) {
        var out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }
}
