package io.archlens.domain.model;

import io.archlens.domain.model.C4.Edge;
import io.archlens.domain.model.C4.Level;
import io.archlens.domain.model.C4.Node;
import io.archlens.domain.model.C4.NodeType;
import io.archlens.domain.model.C4View.Kind;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Derives the standard C4 views from a graph. Relationships are "lifted": an edge between two
 * components appears between their containers on L2 and between their systems on L1, so every
 * view shows what actually flows at that zoom level. Deterministic.
 */
public final class C4Views {

    private final C4Graph graph;
    private final Map<String, Node> byId = new LinkedHashMap<>();

    private C4Views(C4Graph graph) {
        this.graph = graph;
        graph.nodes().forEach(n -> byId.put(n.id(), n));
    }

    public static List<C4View> of(C4Graph graph) {
        return new C4Views(graph).build();
    }

    private List<C4View> build() {
        var views = new ArrayList<C4View>();
        views.add(context());
        for (Node system : graph.nodes()) {
            if (system.type() == NodeType.SYSTEM && hasChildren(system)) views.add(containers(system));
        }
        for (Node container : graph.nodes()) {
            if (container.type() == NodeType.CONTAINER && hasChildren(container)) views.add(components(container));
        }
        return views;
    }

    private C4View context() {
        var inside = graph.nodesAt(Level.L1);
        var edges = lift(n -> ancestorAt(n, Level.L1), e -> true);
        return new C4View("context", Kind.CONTEXT, "System Context: " + graph.repo(), null, inside, List.of(), edges);
    }

    private C4View containers(Node system) {
        var inside = children(system);
        Set<String> insideIds = ids(inside);
        Function<Node, Node> at = n -> n.level() == Level.L3 ? parent(n) : n;
        var edges = lift(at, e -> (insideIds.contains(e.from()) || insideIds.contains(e.to()))
                && !e.from().equals(system.id()) && !e.to().equals(system.id()));
        return new C4View("containers:" + system.id(), Kind.CONTAINER, "Containers: " + system.name(), system, inside,
                outside(edges, insideIds), edges);
    }

    private C4View components(Node container) {
        var inside = children(container);
        Set<String> insideIds = ids(inside);
        Set<String> enclosing = new LinkedHashSet<>(List.of(container.id()));
        if (container.parent() != null) enclosing.add(container.parent());
        Function<Node, Node> at = n -> n.level() == Level.L3 && !insideIds.contains(n.id()) ? parent(n) : n;
        var edges = lift(at, e -> (insideIds.contains(e.from()) || insideIds.contains(e.to()))
                && !enclosing.contains(e.from()) && !enclosing.contains(e.to()));
        return new C4View("components:" + container.id(), Kind.COMPONENT, "Components: " + container.name(), container,
                inside, outside(edges, insideIds), edges);
    }

    /**
     * Maps both endpoints of every edge with {@code at}, drops self-loops and edges rejected by
     * {@code keep}, and de-duplicates by (from, to). Edges already at the target level win over
     * lifted ones, so hand-written L1/L2 labels are preferred.
     */
    private List<Edge> lift(Function<Node, Node> at, java.util.function.Predicate<Edge> keep) {
        var ordered = new ArrayList<>(graph.edges());
        ordered.sort(Comparator.comparingInt(this::depth)); // stable: shallow (explicit) edges first
        var result = new LinkedHashMap<String, Edge>();
        for (Edge e : ordered) {
            Node from = byId.get(e.from());
            Node to = byId.get(e.to());
            if (from == null || to == null) continue;
            Node f = at.apply(from);
            Node t = at.apply(to);
            if (f == null || t == null || f.id().equals(t.id())) continue;
            var lifted = new Edge(f.id(), t.id(), e.kind(), e.label(), e.evidence());
            if (keep.test(lifted)) result.putIfAbsent(f.id() + "->" + t.id(), lifted);
        }
        // present in original graph order for readable diagrams
        var byOriginalOrder = new ArrayList<>(result.values());
        byOriginalOrder.sort(Comparator.comparingInt(e -> firstIndex(e.from(), e.to())));
        return byOriginalOrder;
    }

    private int depth(Edge e) {
        Node f = byId.get(e.from());
        Node t = byId.get(e.to());
        if (f == null || t == null) return Integer.MAX_VALUE;
        return f.level().ordinal() + t.level().ordinal();
    }

    private int firstIndex(String from, String to) {
        int i = 0;
        for (Node n : graph.nodes()) {
            if (n.id().equals(from)) return i * 1000 + index(to);
            i++;
        }
        return Integer.MAX_VALUE;
    }

    private int index(String id) {
        int i = 0;
        for (Node n : graph.nodes()) {
            if (n.id().equals(id)) return i;
            i++;
        }
        return 999;
    }

    private List<Node> outside(List<Edge> edges, Set<String> insideIds) {
        Set<String> ids = new LinkedHashSet<>();
        edges.forEach(e -> {
            if (!insideIds.contains(e.from())) ids.add(e.from());
            if (!insideIds.contains(e.to())) ids.add(e.to());
        });
        return graph.nodes().stream().filter(n -> ids.contains(n.id())).toList();
    }

    private Node ancestorAt(Node n, Level level) {
        Node current = n;
        while (current != null && current.level().ordinal() > level.ordinal()) current = parent(current);
        return current;
    }

    private Node parent(Node n) {
        return n.parent() == null ? null : byId.get(n.parent());
    }

    private boolean hasChildren(Node n) {
        return graph.nodes().stream().anyMatch(c -> n.id().equals(c.parent()));
    }

    private List<Node> children(Node n) {
        return graph.nodes().stream().filter(c -> n.id().equals(c.parent())).toList();
    }

    private static Set<String> ids(List<Node> nodes) {
        Set<String> ids = new LinkedHashSet<>();
        nodes.forEach(n -> ids.add(n.id()));
        return ids;
    }
}
