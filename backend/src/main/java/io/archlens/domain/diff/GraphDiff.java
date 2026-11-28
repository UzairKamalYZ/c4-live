package io.archlens.domain.diff;

import io.archlens.domain.model.C4;

import java.util.List;

/**
 * Architecture changes between two snapshots of a repository.
 *
 * <p>Nodes are matched by id, then (for ids the LLM may have renamed) by type + normalised name;
 * {@code previousId} is set when a match was made by name. Only structural fields count as a
 * change (name, type, parent, tech) — descriptions and evidence paths are reworded too often to
 * be signal. Edges are identified by (from, to, kind) after id matching.
 */
public record GraphDiff(String repo, String fromSha, String toSha, List<NodeChange> nodes, List<EdgeChange> edges,
                        List<ViolationChange> violations, Summary summary) {

    public enum ChangeType { ADDED, REMOVED, CHANGED }

    public record NodeChange(ChangeType type, String id, String previousId, String name, C4.NodeType nodeType,
                             C4.Level level, List<String> changedFields, C4.Node before, C4.Node after) {
    }

    public record EdgeChange(ChangeType type, String from, String to, C4.EdgeKind kind, String label,
                             List<String> evidence) {
    }

    /** ADDED = new violation, REMOVED = resolved. */
    public record ViolationChange(ChangeType type, C4.Violation violation) {
    }

    public record Summary(int addedNodes, int removedNodes, int changedNodes, int addedEdges, int removedEdges,
                          int newViolations, int resolvedViolations) {

        public boolean isEmpty() {
            return addedNodes + removedNodes + changedNodes + addedEdges + removedEdges + newViolations
                    + resolvedViolations == 0;
        }
    }

    public GraphDiff {
        nodes = List.copyOf(nodes);
        edges = List.copyOf(edges);
        violations = List.copyOf(violations);
    }
}
