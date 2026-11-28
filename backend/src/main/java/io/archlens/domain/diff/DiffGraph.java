package io.archlens.domain.diff;

import io.archlens.domain.diff.GraphDiff.ChangeType;
import io.archlens.domain.model.C4.Edge;
import io.archlens.domain.model.C4.Node;
import io.archlens.domain.model.C4Graph;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Union of two snapshots for the visual diff: everything in "to", plus what was removed from
 * "from" (re-parented onto the matched ids), with a change status per node and edge.
 *
 * @param nodeStatus id → status for added/removed/changed nodes (absent = unchanged)
 * @param edgeStatus "from->to" → status for added/removed edges
 */
public record DiffGraph(C4Graph union, Map<String, ChangeType> nodeStatus, Map<String, ChangeType> edgeStatus) {

    public static String edgeKey(String from, String to) {
        return from + "->" + to;
    }

    public static DiffGraph of(C4Graph from, C4Graph to, GraphDiff diff) {
        Map<String, String> ids = GraphDiffer.matchNodes(from, to);
        var nodeStatus = new LinkedHashMap<String, ChangeType>();
        var nodes = new ArrayList<>(to.nodes());
        for (var change : diff.nodes()) {
            switch (change.type()) {
                case ADDED, CHANGED -> nodeStatus.put(change.id(), change.type());
                case REMOVED -> {
                    Node b = change.before();
                    String parent = b.parent() == null ? null : ids.getOrDefault(b.parent(), b.parent());
                    nodes.add(new Node(b.id(), b.name(), b.level(), b.type(), parent, b.tech(), b.description(), b.paths()));
                    nodeStatus.put(b.id(), ChangeType.REMOVED);
                }
            }
        }
        var edgeStatus = new LinkedHashMap<String, ChangeType>();
        List<Edge> edges = new ArrayList<>(to.edges());
        for (var change : diff.edges()) {
            edgeStatus.putIfAbsent(edgeKey(change.from(), change.to()), change.type());
            if (change.type() == ChangeType.REMOVED) {
                edges.add(new Edge(change.from(), change.to(), change.kind(), change.label(), change.evidence()));
            }
        }
        var union = new C4Graph(to.repo(), to.commitSha(), to.generatedAt(), nodes, edges, to.violations(), to.unknowns());
        return new DiffGraph(union, nodeStatus, edgeStatus);
    }
}
