package io.archlens.domain.model;

import io.archlens.domain.model.C4.Edge;
import io.archlens.domain.model.C4.Level;
import io.archlens.domain.model.C4.Node;
import io.archlens.domain.model.C4.NodeType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Semantic checks the JSON schema cannot express. Deterministic; issues are ordered by
 * rule then by appearance so repair prompts are stable.
 */
public final class C4GraphValidator {

    private final Set<String> files;
    private final Set<String> directories;

    /** @param treePaths every file path in the repository tree at the analysed commit */
    public C4GraphValidator(Set<String> treePaths) {
        this.files = Set.copyOf(treePaths);
        var dirs = new HashSet<String>();
        for (String p : treePaths) {
            for (int i = p.indexOf('/'); i > 0; i = p.indexOf('/', i + 1)) dirs.add(p.substring(0, i));
        }
        this.directories = Set.copyOf(dirs);
    }

    public List<ValidationIssue> validate(C4Draft draft) {
        var issues = new ArrayList<ValidationIssue>();
        Map<String, Node> byId = new HashMap<>();

        for (Node n : draft.nodes()) {
            if (byId.putIfAbsent(n.id(), n) != null) {
                issues.add(issue("duplicate-id", "Node id '" + n.id() + "' is used more than once; ids must be unique."));
            }
        }
        if (draft.nodes().stream().noneMatch(n -> n.type() == NodeType.SYSTEM)) {
            issues.add(issue("missing-system", "There must be at least one node of type 'system' on level L1 for this repository."));
        }

        for (Node n : draft.nodes()) {
            checkLevel(n, issues);
            checkParent(n, byId, issues);
            checkPaths("Node '" + n.id() + "'", "paths", n.paths(), issues);
        }

        Set<String> connected = new HashSet<>();
        for (Edge e : draft.edges()) {
            String label = "Edge " + e.from() + " -> " + e.to();
            if (!byId.containsKey(e.from())) {
                issues.add(issue("unknown-edge-source", label + " references unknown node '" + e.from() + "'."));
            }
            if (!byId.containsKey(e.to())) {
                issues.add(issue("unknown-edge-target", label + " references unknown node '" + e.to() + "'."));
            }
            if (e.from().equals(e.to())) {
                issues.add(issue("self-edge", label + " connects a node to itself."));
            }
            checkPaths(label, "evidence", e.evidence(), issues);
            connected.add(e.from());
            connected.add(e.to());
        }

        // children count as connected: a container whose components talk to others is not an orphan
        Set<String> connectedViaChildren = new HashSet<>(connected);
        for (Node n : draft.nodes()) {
            if (connected.contains(n.id()) && n.parent() != null) connectedViaChildren.add(n.parent());
        }
        for (Node n : draft.nodes()) {
            if (n.type().isContainerLike() && !connectedViaChildren.contains(n.id())) {
                issues.add(issue("orphan-container", "Node '" + n.id() + "' (" + n.type().wire()
                        + ") has no relationships; add at least one evidenced edge or remove it."));
            }
        }
        return issues;
    }

    private static void checkLevel(Node n, List<ValidationIssue> issues) {
        if (n.type().level() != n.level()) {
            issues.add(issue("level-type-mismatch", "Node '" + n.id() + "' has type '" + n.type().wire()
                    + "' which belongs on level " + n.type().level() + ", not " + n.level() + "."));
        }
    }

    private static void checkParent(Node n, Map<String, Node> byId, List<ValidationIssue> issues) {
        Level level = n.type().level();
        if (level == Level.L1) {
            if (n.parent() != null) {
                issues.add(issue("invalid-parent", "Node '" + n.id() + "' is on L1 and must have parent null."));
            }
            return;
        }
        if (n.parent() == null) {
            issues.add(issue("missing-parent", "Node '" + n.id() + "' (" + n.type().wire() + ") must have a parent: "
                    + (level == Level.L2 ? "the id of a 'system' node." : "the id of a 'container' node.")));
            return;
        }
        Node parent = byId.get(n.parent());
        if (parent == null) {
            issues.add(issue("unknown-parent", "Node '" + n.id() + "' has parent '" + n.parent() + "' which does not exist."));
        } else if (level == Level.L2 && parent.type() != NodeType.SYSTEM) {
            issues.add(issue("invalid-parent", "Node '" + n.id() + "' is on L2; its parent must be a 'system' node, but '"
                    + parent.id() + "' is '" + parent.type().wire() + "'."));
        } else if (level == Level.L3 && parent.type() != NodeType.CONTAINER) {
            issues.add(issue("invalid-parent", "Node '" + n.id() + "' is a component; its parent must be a 'container' node, but '"
                    + parent.id() + "' is '" + parent.type().wire() + "'."));
        }
    }

    private void checkPaths(String subject, String field, List<String> paths, List<ValidationIssue> issues) {
        if (paths.isEmpty()) {
            issues.add(issue("missing-evidence", subject + " must cite at least one repository path in '" + field + "'."));
            return;
        }
        var unknown = new TreeSet<String>();
        for (String p : paths) {
            if (!exists(p)) unknown.add(p);
        }
        if (!unknown.isEmpty()) {
            issues.add(issue("unknown-path", subject + " cites paths that do not exist in the repository: "
                    + String.join(", ", unknown) + ". Use only paths from the ALLOWED PATHS list."));
        }
    }

    /** Files must match exactly; directories are accepted with or without a trailing slash. */
    boolean exists(String path) {
        String p = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        return files.contains(p) || directories.contains(p);
    }

    private static ValidationIssue issue(String code, String message) {
        return new ValidationIssue(code, message);
    }
}
