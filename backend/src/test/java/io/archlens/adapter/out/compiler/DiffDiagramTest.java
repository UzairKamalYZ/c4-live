package io.archlens.adapter.out.compiler;

import io.archlens.domain.diff.DiffGraph;
import io.archlens.domain.diff.GraphDiffer;
import io.archlens.domain.model.C4Views;
import io.archlens.domain.model.SourceLinks;
import io.archlens.testsupport.GraphEdits;
import io.archlens.testsupport.Graphs;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** Visual diff output; goldens are parsed by mermaid.js in the frontend contract test. */
class DiffDiagramTest {

    @Test
    void stylesAddedRemovedAndChangedElements() throws IOException {
        var now = Graphs.shop();
        var before = GraphEdits.atCommit(
                GraphEdits.withoutNodes(GraphEdits.mapNodes(now, n -> n.id().equals("orders-db")
                                ? new io.archlens.domain.model.C4.Node(n.id(), n.name(), n.level(), n.type(), n.parent(), "MySQL 8",
                                n.description(), n.paths()) : n),
                        n -> n.id().equals("cache") || n.id().equals("shipping-gateway") || n.id().equals("shipping-api")),
                "1111111111111111111111111111111111111111", Instant.parse("2026-11-01T00:00:00Z"));
        var after = GraphEdits.withoutNodes(now, n -> n.id().equals("payments-api"));
        var diff = GraphDiffer.diff(before, after);
        var dg = DiffGraph.of(before, after, diff);

        var views = new MermaidC4Compiler().render(dg, C4Views.of(dg.union()), SourceLinks.of(after));

        String containers = views.get("containers:acme-shop");
        assertThat(containers).contains("UpdateElementStyle(cache, $bgColor=\"" + MermaidC4Compiler.ADDED)
                .contains("UpdateElementStyle(payments_api, $bgColor=\"" + MermaidC4Compiler.REMOVED)
                .contains("UpdateElementStyle(orders_db, $bgColor=\"" + MermaidC4Compiler.CHANGED)
                .contains("UpdateRelStyle(inventory_service, cache, $textColor=\"" + MermaidC4Compiler.ADDED);
        assertThat(views.get("context")).contains("UpdateElementStyle(payments_api", "UpdateElementStyle(shipping_api");
        // relationship acme-shop -> shipping-api in L1 is lifted from component edges that are all new
        assertThat(views.get("context")).contains("UpdateRelStyle(acme_shop, shipping_api");

        for (var view : views.entrySet()) {
            CompilerGoldenTest.golden("diff/" + view.getKey().replace(':', '_') + ".mmd", view.getValue());
        }
    }
}
