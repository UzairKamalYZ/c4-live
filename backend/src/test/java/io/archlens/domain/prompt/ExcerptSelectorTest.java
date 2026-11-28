package io.archlens.domain.prompt;

import io.archlens.adapter.out.analysis.DefaultExtractors;
import io.archlens.application.service.StaticAnalysisService;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.source.SourceSnapshot;
import io.archlens.testsupport.SampleRepos;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ExcerptSelectorTest {

    private static SourceSnapshot snapshot;
    private static FactSheet facts;

    @BeforeAll
    static void load() {
        snapshot = SampleRepos.snapshot("shop");
        facts = new StaticAnalysisService(DefaultExtractors.all(new ObjectMapper())).analyze(snapshot);
    }

    @Test
    void ordersByArchitecturalSignal() {
        var excerpts = ExcerptSelector.select(snapshot, facts, 50_000);

        assertThat(excerpts).extracting(Excerpt::path).startsWith(
                "README.md",
                "inventory-service/src/main/java/com/acme/inventory/InventoryApplication.java",
                "order-service/src/main/java/com/acme/order/OrderApplication.java",
                "docker-compose.yml",
                "inventory-service/src/main/java/com/acme/inventory/StockController.java");
        assertThat(excerpts).extracting(Excerpt::reason).contains("controller", "message listener", "outbound client", "configuration");
    }

    @Test
    void staysWithinBudget() {
        for (int budget : List.of(200, 1_000, 3_000)) {
            var excerpts = ExcerptSelector.select(snapshot, facts, budget);
            assertThat(excerpts.stream().mapToInt(Excerpt::estimatedTokens).sum()).isLessThanOrEqualTo(budget);
        }
        assertThat(ExcerptSelector.select(snapshot, facts, 10)).isEmpty();
    }

    @Test
    void redactsSecretsInExcerpts() {
        var all = String.join("\n", ExcerptSelector.select(snapshot, facts, 50_000).stream().map(Excerpt::content).toList());

        assertThat(all).doesNotContain("s3cr3t-do-not-leak", "hunter2", "also-secret").contains(SecretRedactor.MASK);
    }

    @Test
    void longFilesAreCappedInLinesAndFlagged() {
        String longReadme = "line\n".repeat(500);
        var tree = List.of(new io.archlens.domain.source.TreeEntry("README.md", longReadme.length()));
        var synthetic = new SourceSnapshot(snapshot.repo(), "main", SampleRepos.SHA, tree, false,
                java.util.Map.of("README.md", longReadme), List.of());
        var emptyFacts = new io.archlens.domain.facts.FactCollector(synthetic).build();

        var excerpt = ExcerptSelector.select(synthetic, emptyFacts, 50_000).getFirst();
        assertThat(excerpt.truncated()).isTrue();
        assertThat(excerpt.content().split("\n")).hasSize(ExcerptSelector.MAX_LINES);

        var byBudget = ExcerptSelector.select(synthetic, emptyFacts, 200).getFirst();
        assertThat(byBudget.truncated()).isTrue();
        assertThat(byBudget.estimatedTokens()).isLessThanOrEqualTo(200);
    }

    @Test
    void deterministic() {
        assertThat(ExcerptSelector.select(snapshot, facts, 8_000)).isEqualTo(ExcerptSelector.select(snapshot, facts, 8_000));
    }
}
