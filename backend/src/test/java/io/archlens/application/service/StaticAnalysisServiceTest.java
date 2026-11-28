package io.archlens.application.service;

import io.archlens.application.port.out.FactExtractor;
import io.archlens.domain.facts.FactCollector;
import io.archlens.domain.facts.FactSheet.CodeComponent;
import io.archlens.domain.facts.FactSheet.Stereotype;
import io.archlens.domain.repo.RepoCoordinates;
import io.archlens.domain.source.SourceSnapshot;
import io.archlens.domain.source.TreeEntry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

import static org.assertj.core.api.Assertions.assertThat;

class StaticAnalysisServiceTest {

    private static final SourceSnapshot SNAPSHOT = new SourceSnapshot(new RepoCoordinates("acme", "shop"), "main",
            "0123456789abcdef0123456789abcdef01234567",
            List.of(new TreeEntry("A.java", 10)), false, Map.of("A.java", "class A {}"), List.of());

    private static FactExtractor extractor(String name, BiConsumer<SourceSnapshot, FactCollector> body) {
        return new FactExtractor() {
            public String name() { return name; }
            public void extract(SourceSnapshot s, FactCollector c) { body.accept(s, c); }
        };
    }

    @Test
    void failingExtractorBecomesWarningAndOthersStillRun() {
        var service = new StaticAnalysisService(List.of(
                extractor("boom", (s, c) -> { throw new IllegalStateException("bad file"); }),
                extractor("ok", (s, c) -> c.addComponent(
                        new CodeComponent("A", "A", Stereotype.SERVICE, ".", List.of("A.java"))))));

        var sheet = service.analyze(SNAPSHOT);

        assertThat(sheet.components()).hasSize(1);
        assertThat(sheet.warnings()).containsExactly("Extractor 'boom' failed: IllegalStateException: bad file");
        assertThat(sheet.commitSha()).isEqualTo(SNAPSHOT.commitSha());
        assertThat(sheet.languages()).singleElement().satisfies(l -> assertThat(l.language()).isEqualTo("Java"));
    }

    @Test
    void runsExtractorsInStableNameOrder() {
        var order = new ArrayList<String>();
        var service = new StaticAnalysisService(List.of(
                extractor("zeta", (s, c) -> order.add("zeta")),
                extractor("alpha", (s, c) -> order.add("alpha"))));

        service.analyze(SNAPSHOT);

        assertThat(order).containsExactly("alpha", "zeta");
    }
}
