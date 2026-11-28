package io.archlens.domain.facts;

import io.archlens.domain.facts.FactSheet.CodeComponent;
import io.archlens.domain.facts.FactSheet.DataStore;
import io.archlens.domain.facts.FactSheet.Endpoint;
import io.archlens.domain.facts.FactSheet.ImportEdge;
import io.archlens.domain.facts.FactSheet.Stereotype;
import io.archlens.domain.repo.RepoCoordinates;
import io.archlens.domain.source.SourceSnapshot;
import io.archlens.domain.source.TreeEntry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FactCollectorTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private final SourceSnapshot snapshot = new SourceSnapshot(new RepoCoordinates("acme", "shop"), "main", SHA,
            List.of(
                    new TreeEntry("orders/pom.xml", 1),
                    new TreeEntry("orders/src/main/java/o/api/C.java", 1),
                    new TreeEntry("orders/src/main/java/o/domain/S.java", 1),
                    new TreeEntry("orders/src/main/java/o/domain/T.java", 1),
                    new TreeEntry("billing/pom.xml", 1),
                    new TreeEntry("billing/src/main/java/b/B.java", 1),
                    new TreeEntry("orders/application.yml", 1),
                    new TreeEntry("billing/application.yml", 1)),
            false, Map.of(), List.of());

    private final FactCollector collector = new FactCollector(snapshot);

    @Test
    void rejectsFactsCitingPathsOutsideTheTree() {
        collector.addEndpoint(new Endpoint("GET", "/x", "C#x", "orders", List.of("orders/Invented.java")));
        collector.addEndpoint(new Endpoint("GET", "/y", "C#y", "orders", List.of()));
        collector.addEndpoint(new Endpoint("GET", "/z", "C#z", "orders", List.of("orders/src/main/java/o/api/C.java")));

        var sheet = collector.build();

        assertThat(sheet.endpoints()).extracting(Endpoint::path).containsExactly("/z");
        assertThat(sheet.warnings()).anyMatch(w -> w.contains("orders/Invented.java"));
        assertThat(sheet.warnings()).anyMatch(w -> w.contains("without evidence"));
    }

    @Test
    void mergesDataStoresUsedByMultipleModules() {
        collector.addDataStore(new DataStore("postgresql", "db", "orders", List.of("orders"), List.of("orders/application.yml")));
        collector.addDataStore(new DataStore("postgresql", "db", "orders", List.of("billing"), List.of("billing/application.yml")));
        collector.addDataStore(new DataStore("redis", "cache", null, List.of("orders"), List.of("orders/application.yml")));

        var stores = collector.build().dataStores();

        assertThat(stores).hasSize(2);
        assertThat(stores.getFirst().modules()).containsExactly("billing", "orders");
        assertThat(stores.getFirst().evidence()).containsExactly("billing/application.yml", "orders/application.yml");
    }

    @Test
    void buildsInternalImportGraphAndModuleEdges() {
        collector.declarePackage("o.api", "orders/src/main/java/o/api/C.java");
        collector.declarePackage("o.domain", "orders/src/main/java/o/domain/S.java");
        collector.declarePackage("o.domain", "orders/src/main/java/o/domain/T.java");
        collector.declarePackage("b", "billing/src/main/java/b/B.java");
        collector.addImport("o.api", "o.domain", "orders/src/main/java/o/api/C.java");
        collector.addImport("o.api", "org.springframework.web", "orders/src/main/java/o/api/C.java"); // external
        collector.addImport("o.domain", "o.domain", "orders/src/main/java/o/domain/S.java");         // self
        collector.addImport("b", "o.domain", "billing/src/main/java/b/B.java");

        var graph = collector.build().importGraph();

        assertThat(graph.packages()).extracting(p -> p.name() + "@" + p.module() + ":" + p.files())
                .containsExactly("b@billing:1", "o.api@orders:1", "o.domain@orders:2");
        assertThat(graph.packageEdges()).containsExactly(
                new ImportEdge("b", "o.domain", 1, List.of("billing/src/main/java/b/B.java")),
                new ImportEdge("o.api", "o.domain", 1, List.of("orders/src/main/java/o/api/C.java")));
        assertThat(graph.moduleEdges()).containsExactly(
                new ImportEdge("billing", "orders", 1, List.of("billing/src/main/java/b/B.java")));
    }

    @Test
    void outputIsSortedAndDeduplicated() {
        var c = "orders/src/main/java/o/api/C.java";
        collector.addComponent(new CodeComponent("Z", "o.Z", Stereotype.SERVICE, "orders", List.of(c)));
        collector.addComponent(new CodeComponent("A", "o.A", Stereotype.SERVICE, "orders", List.of(c)));
        collector.addComponent(new CodeComponent("A", "o.A", Stereotype.SERVICE, "orders", List.of(c)));

        assertThat(collector.build().components()).extracting(CodeComponent::fqcn).containsExactly("o.A", "o.Z");
    }

    @Test
    void warnsAboutTruncationAndSkippedFiles() {
        var truncated = new SourceSnapshot(snapshot.repo(), "main", SHA, snapshot.tree(), true, Map.of(),
                List.of("orders/pom.xml"));

        assertThat(new FactCollector(truncated).build().warnings())
                .anyMatch(w -> w.contains("truncated"))
                .anyMatch(w -> w.contains("1 candidate files skipped"));
    }
}
