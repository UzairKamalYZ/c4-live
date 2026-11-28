package io.archlens.domain.model;

import io.archlens.domain.model.C4.Edge;
import io.archlens.domain.model.C4.EdgeKind;
import io.archlens.domain.model.C4.Node;
import io.archlens.domain.model.C4.NodeType;
import io.archlens.domain.model.C4View.Kind;
import io.archlens.testsupport.Graphs;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class C4ViewsTest {

    private static Node node(String id, NodeType type, String parent) {
        return new Node(id, id, type.level(), type, parent, "", "", List.of("pom.xml"));
    }

    private static Edge edge(String from, String to, String label) {
        return new Edge(from, to, EdgeKind.REST, label, List.of("pom.xml"));
    }

    /** user → web → api(component) → db; api → ext; plus an explicit L1 edge with its own label. */
    private static C4Graph graph() {
        return new C4Graph("acme/shop", "0".repeat(40), Instant.EPOCH,
                List.of(node("user", NodeType.PERSON, null), node("shop", NodeType.SYSTEM, null),
                        node("ext", NodeType.EXTERNAL_SYSTEM, null),
                        node("web", NodeType.CONTAINER, "shop"), node("svc", NodeType.CONTAINER, "shop"),
                        node("db", NodeType.DATABASE, "shop"),
                        node("api", NodeType.COMPONENT, "svc"), node("repo", NodeType.COMPONENT, "svc")),
                List.of(edge("user", "web", "Uses UI"), edge("web", "api", "Calls API"), edge("api", "repo", "Delegates"),
                        edge("repo", "db", "SQL"), edge("api", "ext", "Notifies"), edge("shop", "ext", "Integrates with")),
                List.of(), List.of());
    }

    @Test
    void buildsContextContainerAndComponentViews() {
        assertThat(C4Views.of(graph())).extracting(C4View::key, C4View::kind)
                .containsExactly(tuple("context", Kind.CONTEXT), tuple("containers:shop", Kind.CONTAINER),
                        tuple("components:svc", Kind.COMPONENT));
    }

    @Test
    void contextLiftsEdgesToSystemsAndPrefersExplicitL1Labels() {
        var context = C4Views.of(graph()).getFirst();

        assertThat(context.inside()).extracting(Node::id).containsExactly("user", "shop", "ext");
        assertThat(context.edges()).extracting(Edge::from, Edge::to, Edge::label)
                .containsExactly(tuple("user", "shop", "Uses UI"), tuple("shop", "ext", "Integrates with"));
    }

    @Test
    void containerViewLiftsComponentsAndShowsNeighboursOutsideBoundary() {
        var containers = C4Views.of(graph()).get(1);

        assertThat(containers.boundary().id()).isEqualTo("shop");
        assertThat(containers.inside()).extracting(Node::id).containsExactly("web", "svc", "db");
        assertThat(containers.outside()).extracting(Node::id).containsExactly("user", "ext");
        assertThat(containers.edges()).extracting(Edge::from, Edge::to)
                .containsExactly(tuple("user", "web"), tuple("web", "svc"), tuple("svc", "ext"), tuple("svc", "db"))
                .doesNotContain(tuple("shop", "ext")); // the boundary itself is not an endpoint
    }

    @Test
    void componentViewKeepsComponentsAndLiftsTheRest() {
        var components = C4Views.of(graph()).get(2);

        assertThat(components.inside()).extracting(Node::id).containsExactly("api", "repo");
        assertThat(components.outside()).extracting(Node::id).containsExactly("ext", "web", "db");
        assertThat(components.edges()).extracting(Edge::from, Edge::to)
                .containsExactlyInAnyOrder(tuple("web", "api"), tuple("api", "repo"), tuple("repo", "db"), tuple("api", "ext"));
    }

    @Test
    void realModelOutputProducesExpectedViews() {
        var views = C4Views.of(Graphs.shop());

        assertThat(views).extracting(C4View::key).containsExactly(
                "context", "containers:acme-shop", "components:order-service", "components:inventory-service");
        var context = views.getFirst();
        assertThat(context.edges()).extracting(Edge::from, Edge::to)
                .contains(tuple("customer", "acme-shop"), tuple("acme-shop", "shipping-api"), tuple("acme-shop", "payments-api"));
        assertThat(context.edges()).allSatisfy(e -> assertThat(e.from()).isNotEqualTo(e.to()));
    }

    @Test
    void deterministic() {
        assertThat(C4Views.of(Graphs.shop())).isEqualTo(C4Views.of(Graphs.shop()));
    }
}
