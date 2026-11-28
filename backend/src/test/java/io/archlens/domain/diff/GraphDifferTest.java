package io.archlens.domain.diff;

import io.archlens.domain.diff.GraphDiff.ChangeType;
import io.archlens.domain.diff.GraphDiff.EdgeChange;
import io.archlens.domain.diff.GraphDiff.NodeChange;
import io.archlens.domain.model.C4;
import io.archlens.domain.model.C4Graph;
import io.archlens.testsupport.GraphEdits;
import io.archlens.testsupport.Graphs;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class GraphDifferTest {

    static final String OLD = "1111111111111111111111111111111111111111";
    private final C4Graph now = Graphs.shop();

    /** The previous commit had no Redis cache and no shipping integration. */
    static C4Graph previous(C4Graph now) {
        var g = GraphEdits.withoutNodes(now, n -> n.id().equals("cache") || n.id().equals("shipping-gateway")
                || n.id().equals("shipping-api"));
        return GraphEdits.atCommit(g, OLD, Instant.parse("2026-11-01T00:00:00Z"));
    }

    @Test
    void identicalGraphsHaveNoChanges() {
        var diff = GraphDiffer.diff(now, now);

        assertThat(diff.summary().isEmpty()).isTrue();
        assertThat(diff.nodes()).isEmpty();
    }

    @Test
    void detectsAddedNodesAndEdges() {
        var diff = GraphDiffer.diff(previous(now), now);

        assertThat(diff.nodes()).extracting(NodeChange::type, NodeChange::id)
                .containsExactlyInAnyOrder(tuple(ChangeType.ADDED, "shipping-api"), tuple(ChangeType.ADDED, "cache"),
                        tuple(ChangeType.ADDED, "shipping-gateway"));
        assertThat(diff.edges()).allSatisfy(e -> assertThat(e.type()).isEqualTo(ChangeType.ADDED))
                .extracting(EdgeChange::from, EdgeChange::to)
                .contains(tuple("inventory-service", "cache"), tuple("order-service", "shipping-api"));
        assertThat(diff.summary().addedNodes()).isEqualTo(3);
        assertThat(diff.fromSha()).isEqualTo(OLD);
    }

    @Test
    void reverseDirectionReportsRemovals() {
        var diff = GraphDiffer.diff(now, previous(now));

        assertThat(diff.summary().removedNodes()).isEqualTo(3);
        assertThat(diff.summary().addedNodes()).isZero();
        assertThat(diff.nodes()).allSatisfy(n -> assertThat(n.before()).isNotNull());
    }

    @Test
    void renamedIdIsMatchedByTypeAndNameAndNotReportedAsAddRemove() {
        var renamed = GraphEdits.renameId(now, "order-jpa-repository", "order-repository");

        var diff = GraphDiffer.diff(now, renamed);

        assertThat(diff.summary().isEmpty()).isTrue(); // same element, same relationships
    }

    @Test
    void structuralChangesButNotRewordingCountAsChanged() {
        var changed = GraphEdits.mapNodes(now, n -> switch (n.id()) {
            case "orders-db" -> new C4.Node(n.id(), n.name(), n.level(), n.type(), n.parent(), "MySQL 8", n.description(), n.paths());
            case "kafka" -> new C4.Node(n.id(), n.name(), n.level(), n.type(), n.parent(), n.tech(), "Reworded description",
                    List.of("docker-compose.yml", "k8s/order-service.yaml"));
            default -> n;
        });

        var diff = GraphDiffer.diff(now, changed);

        assertThat(diff.nodes()).singleElement().satisfies(c -> {
            assertThat(c.type()).isEqualTo(ChangeType.CHANGED);
            assertThat(c.id()).isEqualTo("orders-db");
            assertThat(c.changedFields()).containsExactly("tech");
            assertThat(c.before().tech()).isEqualTo("PostgreSQL 16");
        });
    }

    @Test
    void violationsNewAndResolved() {
        var v1 = new C4.Violation("no-shared-database", C4.Severity.HIGH, "order-service", "orders-db", List.of(), "split");
        var v2 = new C4.Violation("no-cycles", C4.Severity.MEDIUM, "a", "b", List.of(), null);
        var before = GraphEdits.withViolations(now, List.of(v1));
        var after = GraphEdits.withViolations(now, List.of(v2));

        var diff = GraphDiffer.diff(before, after);

        assertThat(diff.violations()).extracting(c -> c.type(), c -> c.violation().ruleId())
                .containsExactly(tuple(ChangeType.ADDED, "no-cycles"), tuple(ChangeType.REMOVED, "no-shared-database"));
        assertThat(diff.summary().newViolations()).isEqualTo(1);
        assertThat(diff.summary().resolvedViolations()).isEqualTo(1);
    }

    @Test
    void diffGraphContainsUnionWithStatuses() {
        var diff = GraphDiffer.diff(now, previous(now));

        var dg = DiffGraph.of(now, previous(now), diff);

        assertThat(dg.union().nodes()).extracting(C4.Node::id).contains("cache", "shipping-api");
        assertThat(dg.nodeStatus()).containsEntry("cache", ChangeType.REMOVED);
        assertThat(dg.edgeStatus()).containsEntry(DiffGraph.edgeKey("inventory-service", "cache"), ChangeType.REMOVED);
        assertThat(dg.union().commitSha()).isEqualTo(OLD);
    }
}
