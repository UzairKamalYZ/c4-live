package io.archlens.domain.model;

import io.archlens.domain.model.C4.Edge;
import io.archlens.domain.model.C4.EdgeKind;
import io.archlens.domain.model.C4.Level;
import io.archlens.domain.model.C4.Node;
import io.archlens.domain.model.C4.NodeType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class C4GraphValidatorTest {

    private static final Set<String> TREE = Set.of("pom.xml", "svc/pom.xml", "svc/src/A.java", "docker-compose.yml");
    private final C4GraphValidator validator = new C4GraphValidator(TREE);

    private static Node node(String id, NodeType type, String parent, String... paths) {
        return new Node(id, id, type.level(), type, parent, "", "", List.of(paths));
    }

    private static Edge edge(String from, String to, String... evidence) {
        return new Edge(from, to, EdgeKind.REST, "", List.of(evidence));
    }

    /** system → container → component, container talks to a database. */
    private static List<Node> validNodes() {
        return new ArrayList<>(List.of(
                node("shop", NodeType.SYSTEM, null, "pom.xml"),
                node("svc", NodeType.CONTAINER, "shop", "svc/pom.xml"),
                node("db", NodeType.DATABASE, "shop", "docker-compose.yml"),
                node("api", NodeType.COMPONENT, "svc", "svc/src/A.java")));
    }

    private static List<Edge> validEdges() {
        return new ArrayList<>(List.of(edge("svc", "db", "docker-compose.yml")));
    }

    private List<String> codes(List<Node> nodes, List<Edge> edges) {
        return validator.validate(new C4Draft(nodes, edges, List.of())).stream().map(ValidationIssue::code).toList();
    }

    @Test
    void acceptsValidModel() {
        assertThat(codes(validNodes(), validEdges())).isEmpty();
    }

    @Test
    void acceptsDirectoryPaths() {
        var nodes = validNodes();
        nodes.set(1, node("svc", NodeType.CONTAINER, "shop", "svc/", "svc/src"));
        assertThat(codes(nodes, validEdges())).isEmpty();
    }

    @Test
    void duplicateIds() {
        var nodes = validNodes();
        nodes.add(node("db", NodeType.DATABASE, "shop", "docker-compose.yml"));
        assertThat(codes(nodes, validEdges())).containsExactly("duplicate-id");
    }

    @Test
    void edgesMustReferenceExistingNodes() {
        var edges = validEdges();
        edges.add(edge("svc", "ghost", "pom.xml"));
        edges.add(edge("phantom", "svc", "pom.xml"));
        assertThat(codes(validNodes(), edges)).containsExactly("unknown-edge-target", "unknown-edge-source");
    }

    @Test
    void citedPathsMustExist() {
        var nodes = validNodes();
        nodes.set(3, node("api", NodeType.COMPONENT, "svc", "svc/src/Invented.java"));
        var issues = validator.validate(new C4Draft(nodes, validEdges(), List.of()));
        assertThat(issues).singleElement().satisfies(i -> {
            assertThat(i.code()).isEqualTo("unknown-path");
            assertThat(i.message()).contains("svc/src/Invented.java").contains("ALLOWED PATHS");
        });
    }

    @Test
    void evidenceIsMandatory() {
        var nodes = validNodes();
        nodes.set(0, node("shop", NodeType.SYSTEM, null));
        var edges = List.of(edge("svc", "db"));
        assertThat(codes(nodes, edges)).containsExactly("missing-evidence", "missing-evidence");
    }

    @Test
    void orphanContainersAreRejectedButChildEdgesCount() {
        var nodes = validNodes();
        nodes.add(node("queue", NodeType.QUEUE, "shop", "docker-compose.yml"));
        assertThat(codes(nodes, validEdges())).containsExactly("orphan-container");

        // a container whose component has an edge is connected
        var edges = List.of(edge("api", "db", "svc/src/A.java"));
        assertThat(codes(validNodes(), edges)).isEmpty();
    }

    @Test
    void parentRules() {
        var nodes = validNodes();
        nodes.set(1, node("svc", NodeType.CONTAINER, null, "svc/pom.xml"));          // L2 without parent
        nodes.set(3, node("api", NodeType.COMPONENT, "shop", "svc/src/A.java"));     // component under system
        nodes.add(node("user", NodeType.PERSON, "shop", "pom.xml"));                  // L1 with parent
        nodes.add(node("w", NodeType.CONTAINER, "nope", "pom.xml"));                  // unknown parent
        var edges = new ArrayList<>(validEdges());
        edges.add(edge("w", "db", "pom.xml"));
        assertThat(codes(nodes, edges)).containsExactlyInAnyOrder(
                "missing-parent", "invalid-parent", "invalid-parent", "unknown-parent");
    }

    @Test
    void levelMustMatchType() {
        var nodes = validNodes();
        nodes.set(2, new Node("db", "db", Level.L3, NodeType.DATABASE, "shop", "", "", List.of("docker-compose.yml")));
        assertThat(codes(nodes, validEdges())).containsExactly("level-type-mismatch");
    }

    @Test
    void requiresSystemAndRejectsSelfEdges() {
        var nodes = List.of(node("p", NodeType.PERSON, null, "pom.xml"));
        assertThat(codes(nodes, List.of(edge("p", "p", "pom.xml")))).containsExactly("missing-system", "self-edge");
    }

    @Test
    void normalizationMergesDuplicateEdges() {
        var draft = new C4Draft(validNodes(), List.of(
                edge("svc", "db", "docker-compose.yml"),
                new Edge("svc", "db", EdgeKind.REST, "reads", List.of("svc/pom.xml", "docker-compose.yml"))), List.of(" x ", "x"));

        var normalized = draft.normalized();

        assertThat(normalized.edges()).singleElement().satisfies(e -> {
            assertThat(e.label()).isEqualTo("reads");
            assertThat(e.evidence()).containsExactly("docker-compose.yml", "svc/pom.xml");
        });
        assertThat(normalized.unknowns()).containsExactly("x");
    }
}
