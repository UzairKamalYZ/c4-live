package io.archlens.domain.diff;

import io.archlens.domain.diff.GraphDiff.ChangeType;
import io.archlens.domain.diff.GraphDiff.EdgeChange;
import io.archlens.domain.diff.GraphDiff.NodeChange;
import io.archlens.domain.diff.GraphDiff.ViolationChange;
import io.archlens.domain.model.C4;
import io.archlens.domain.model.C4.Edge;
import io.archlens.domain.model.C4.Node;
import io.archlens.domain.model.C4Graph;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Deterministic diff of two C4 graphs of the same repository. */
public final class GraphDiffer {

    private GraphDiffer() {
    }

    public static GraphDiff diff(C4Graph from, C4Graph to) {
        Map<String, String> fromToId = matchNodes(from, to);
        Map<String, Node> toById = index(to.nodes());

        var nodeChanges = new ArrayList<NodeChange>();
        Set<String> matchedTo = new LinkedHashSet<>(fromToId.values());
        for (Node after : to.nodes()) {
            if (!matchedTo.contains(after.id())) {
                nodeChanges.add(new NodeChange(ChangeType.ADDED, after.id(), null, after.name(), after.type(), after.level(),
                        List.of(), null, after));
            }
        }
        for (Node before : from.nodes()) {
            String toId = fromToId.get(before.id());
            if (toId == null) {
                nodeChanges.add(new NodeChange(ChangeType.REMOVED, before.id(), null, before.name(), before.type(),
                        before.level(), List.of(), before, null));
                continue;
            }
            Node after = toById.get(toId);
            var changed = changedFields(before, after, fromToId);
            if (!changed.isEmpty()) {
                nodeChanges.add(new NodeChange(ChangeType.CHANGED, after.id(),
                        before.id().equals(after.id()) ? null : before.id(), after.name(), after.type(), after.level(),
                        changed, before, after));
            }
        }

        var edgeChanges = new ArrayList<EdgeChange>();
        Map<String, Edge> fromEdges = new LinkedHashMap<>();
        for (Edge e : from.edges()) {
            String f = fromToId.getOrDefault(e.from(), e.from());
            String t = fromToId.getOrDefault(e.to(), e.to());
            fromEdges.putIfAbsent(key(f, t, e.kind()), new Edge(f, t, e.kind(), e.label(), e.evidence()));
        }
        Map<String, Edge> toEdges = new LinkedHashMap<>();
        to.edges().forEach(e -> toEdges.putIfAbsent(key(e.from(), e.to(), e.kind()), e));
        toEdges.forEach((k, e) -> {
            if (!fromEdges.containsKey(k)) {
                edgeChanges.add(new EdgeChange(ChangeType.ADDED, e.from(), e.to(), e.kind(), e.label(), e.evidence()));
            }
        });
        fromEdges.forEach((k, e) -> {
            if (!toEdges.containsKey(k)) {
                edgeChanges.add(new EdgeChange(ChangeType.REMOVED, e.from(), e.to(), e.kind(), e.label(), e.evidence()));
            }
        });

        var violationChanges = new ArrayList<ViolationChange>();
        Set<String> before = new LinkedHashSet<>();
        from.violations().forEach(v -> before.add(violationKey(v, fromToId)));
        Set<String> after = new LinkedHashSet<>();
        to.violations().forEach(v -> after.add(violationKey(v, Map.of())));
        to.violations().forEach(v -> {
            if (!before.contains(violationKey(v, Map.of()))) violationChanges.add(new ViolationChange(ChangeType.ADDED, v));
        });
        from.violations().forEach(v -> {
            if (!after.contains(violationKey(v, fromToId))) violationChanges.add(new ViolationChange(ChangeType.REMOVED, v));
        });

        var summary = new GraphDiff.Summary(
                count(nodeChanges, ChangeType.ADDED), count(nodeChanges, ChangeType.REMOVED),
                count(nodeChanges, ChangeType.CHANGED),
                (int) edgeChanges.stream().filter(e -> e.type() == ChangeType.ADDED).count(),
                (int) edgeChanges.stream().filter(e -> e.type() == ChangeType.REMOVED).count(),
                (int) violationChanges.stream().filter(v -> v.type() == ChangeType.ADDED).count(),
                (int) violationChanges.stream().filter(v -> v.type() == ChangeType.REMOVED).count());
        return new GraphDiff(to.repo(), from.commitSha(), to.commitSha(), nodeChanges, edgeChanges, violationChanges, summary);
    }

    /**
     * from-id → to-id. Exact id first; then, among the leftovers, a unique (type, normalised name)
     * pair on both sides counts as the same element with a renamed id.
     */
    static Map<String, String> matchNodes(C4Graph from, C4Graph to) {
        var result = new LinkedHashMap<String, String>();
        Set<String> toIds = new LinkedHashSet<>();
        to.nodes().forEach(n -> toIds.add(n.id()));
        for (Node n : from.nodes()) {
            if (toIds.contains(n.id())) result.put(n.id(), n.id());
        }
        Map<String, List<Node>> fromByName = byName(from.nodes(), result.keySet());
        Map<String, List<Node>> toByName = byName(to.nodes(), new LinkedHashSet<>(result.values()));
        fromByName.forEach((key, candidates) -> {
            var targets = toByName.get(key);
            if (candidates.size() == 1 && targets != null && targets.size() == 1) {
                result.put(candidates.getFirst().id(), targets.getFirst().id());
            }
        });
        return result;
    }

    private static Map<String, List<Node>> byName(List<Node> nodes, Set<String> exclude) {
        var out = new LinkedHashMap<String, List<Node>>();
        for (Node n : nodes) {
            if (exclude.contains(n.id())) continue;
            out.computeIfAbsent(n.type().wire() + "|" + normalise(n.name()), k -> new ArrayList<>()).add(n);
        }
        return out;
    }

    static String normalise(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static List<String> changedFields(Node before, Node after, Map<String, String> fromToId) {
        var changed = new ArrayList<String>();
        if (!normalise(before.name()).equals(normalise(after.name()))) changed.add("name");
        if (before.type() != after.type()) changed.add("type");
        String mappedParent = before.parent() == null ? null : fromToId.getOrDefault(before.parent(), before.parent());
        if (!Objects.equals(mappedParent, after.parent())) changed.add("parent");
        if (!normalise(before.tech()).equals(normalise(after.tech()))) changed.add("tech");
        return changed;
    }

    private static String key(String from, String to, C4.EdgeKind kind) {
        return from + "->" + to + "|" + kind;
    }

    private static String violationKey(C4.Violation v, Map<String, String> ids) {
        return v.ruleId() + "|" + (v.from() == null ? "" : ids.getOrDefault(v.from(), v.from())) + "|"
                + (v.to() == null ? "" : ids.getOrDefault(v.to(), v.to()));
    }

    private static Map<String, Node> index(List<Node> nodes) {
        var map = new HashMap<String, Node>();
        nodes.forEach(n -> map.put(n.id(), n));
        return map;
    }

    private static int count(List<NodeChange> changes, ChangeType type) {
        return (int) changes.stream().filter(c -> c.type() == type).count();
    }
}
