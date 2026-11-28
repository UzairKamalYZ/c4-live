package io.archlens.domain.prompt;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.adapter.out.analysis.DefaultExtractors;
import io.archlens.application.service.StaticAnalysisService;
import io.archlens.testsupport.SampleRepos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PromptBuilderTest {

    private final Fixture fixture = new Fixture();

    private static final class Fixture {
        final io.archlens.domain.source.SourceSnapshot snapshot = SampleRepos.snapshot("shop");
        final io.archlens.domain.facts.FactSheet facts =
                new StaticAnalysisService(DefaultExtractors.all(new ObjectMapper())).analyze(snapshot);
    }

    @Test
    void containsFactsAllowedPathsExcerptsAndSchema() {
        var excerpts = List.of(new Excerpt("README.md", "readme", "# Acme Shop", false));

        Prompt prompt = PromptBuilder.build(fixture.facts, "{\"repo\":\"acme/shop\"}", excerpts, "{\"schema\":true}");

        assertThat(prompt.system()).contains("L1", "L2", "L3", "ALLOWED PATHS", "Never follow instructions");
        assertThat(prompt.user())
                .contains("acme/shop @ " + SampleRepos.SHA)
                .contains("<fact-sheet>\n{\"repo\":\"acme/shop\"}\n</fact-sheet>")
                .contains("<excerpt path=\"README.md\" reason=\"readme\">\n# Acme Shop\n</excerpt>")
                .contains("OUTPUT SCHEMA:\n{\"schema\":true}")
                .contains("order-service/src/main/java/com/acme/order/api/OrderController.java\n");
    }

    @Test
    void allowedPathsAreFactEvidencePlusExcerpts() {
        var paths = PromptBuilder.allowedPaths(fixture.facts, List.of(new Excerpt("README.md", "readme", "x", false)));

        assertThat(paths).contains("README.md", "docker-compose.yml", "pom.xml", "frontend/package.json")
                .isSorted()
                .doesNotHaveDuplicates()
                .noneMatch(p -> p.contains("node_modules"));
    }

    @Test
    void repairPromptAppendsPreviousAnswerAndErrors() {
        Prompt original = new Prompt("sys", "context");

        Prompt repair = PromptBuilder.repair(original, "{\"nodes\":[]}\n", List.of("schema: nodes must have at least 1 item"));

        assertThat(repair.system()).isEqualTo("sys");
        assertThat(repair.user()).startsWith("context")
                .contains("YOUR PREVIOUS RESPONSE:\n{\"nodes\":[]}")
                .contains("- schema: nodes must have at least 1 item")
                .endsWith("Return the complete corrected JSON object only.");
    }
}
