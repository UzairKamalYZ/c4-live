package io.archlens.domain.model;

import io.archlens.domain.model.C4.Edge;
import io.archlens.domain.model.C4.Node;

import java.util.List;

/**
 * One diagram: the nodes drawn inside an optional boundary, the related nodes drawn outside
 * it, and the relationships between them (already lifted to this view's level).
 *
 * @param key      stable id: "context", "containers:&lt;systemId&gt;", "components:&lt;containerId&gt;"
 * @param boundary the system (containers view) or container (components view); null for context
 */
public record C4View(String key, Kind kind, String title, Node boundary, List<Node> inside, List<Node> outside,
                     List<Edge> edges) {

    public enum Kind { CONTEXT, CONTAINER, COMPONENT }

    public C4View {
        inside = List.copyOf(inside);
        outside = List.copyOf(outside);
        edges = List.copyOf(edges);
    }
}
