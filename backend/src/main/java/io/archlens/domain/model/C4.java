package io.archlens.domain.model;

import java.util.List;
import java.util.Objects;

/** Vocabulary of the typed C4 graph (matches {@code schema/c4-graph.schema.json}). */
public final class C4 {

    private C4() {
    }

    public enum Level implements WireValue {
        L1, L2, L3;

        @Override
        public String wire() {
            return name();
        }
    }

    public enum NodeType implements WireValue {
        PERSON("person", Level.L1),
        SYSTEM("system", Level.L1),
        EXTERNAL_SYSTEM("external-system", Level.L1),
        CONTAINER("container", Level.L2),
        DATABASE("database", Level.L2),
        QUEUE("queue", Level.L2),
        COMPONENT("component", Level.L3);

        private final String wire;
        private final Level level;

        NodeType(String wire, Level level) {
            this.wire = wire;
            this.level = level;
        }

        @Override
        public String wire() {
            return wire;
        }

        /** The only level this type may appear on. */
        public Level level() {
            return level;
        }

        public boolean isContainerLike() {
            return level == Level.L2;
        }
    }

    public enum EdgeKind implements WireValue {
        REST("rest"), GRPC("grpc"), EVENT("event"), DB("db"), DEPENDS_ON("depends-on");

        private final String wire;

        EdgeKind(String wire) {
            this.wire = wire;
        }

        @Override
        public String wire() {
            return wire;
        }
    }

    public enum Severity implements WireValue {
        HIGH, MEDIUM, LOW;

        @Override
        public String wire() {
            return name().toLowerCase();
        }
    }

    /** @param parent id of the enclosing node (system for L2, container for L3), or null on L1 */
    public record Node(String id, String name, Level level, NodeType type, String parent, String tech,
                       String description, List<String> paths) {
        public Node {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(level, "level");
            Objects.requireNonNull(type, "type");
            name = name == null ? id : name;
            tech = tech == null ? "" : tech;
            description = description == null ? "" : description;
            paths = paths == null ? List.of() : List.copyOf(paths);
        }
    }

    public record Edge(String from, String to, EdgeKind kind, String label, List<String> evidence) {
        public Edge {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
            Objects.requireNonNull(kind, "kind");
            label = label == null ? "" : label;
            evidence = evidence == null ? List.of() : List.copyOf(evidence);
        }
    }

    public record Violation(String ruleId, Severity severity, String from, String to, List<String> evidence,
                            String suggestedFix) {
        public Violation {
            evidence = evidence == null ? List.of() : List.copyOf(evidence);
        }
    }
}
