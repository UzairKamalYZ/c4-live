package io.archlens.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.adapter.out.analysis.DefaultExtractors;
import io.archlens.adapter.out.json.JacksonC4JsonCodec;
import io.archlens.application.port.out.LlmPort.LlmException;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.prompt.LlmBudget;
import io.archlens.domain.source.SourceSnapshot;
import io.archlens.testsupport.FakeLlm;
import io.archlens.testsupport.SampleRepos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelGenerationServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-28T10:00:00Z"), ZoneOffset.UTC);
    private static final JacksonC4JsonCodec CODEC = new JacksonC4JsonCodec(new ObjectMapper());
    private static SourceSnapshot snapshot;
    private static FactSheet facts;

    @BeforeAll
    static void load() {
        snapshot = SampleRepos.snapshot("shop");
        facts = new StaticAnalysisService(DefaultExtractors.all(new ObjectMapper())).analyze(snapshot);
    }

    private static ModelGenerationService service(FakeLlm llm, LlmBudget budget) {
        return new ModelGenerationService(llm, CODEC, budget, CLOCK);
    }

    private static String withInventedPath() {
        return FakeLlm.shopDraft().replace("\"paths\": [\"inventory-service/pom.xml\"]", "\"paths\": [\"inventory-service/Invented.java\"]");
    }

    @Test
    void validFirstAnswerProducesGraphInOneAttempt() {
        var llm = new FakeLlm().thenAnswer(FakeLlm.shopDraft());

        var result = service(llm, LlmBudget.defaults()).generate(facts, snapshot);

        assertThat(result.graph().repo()).isEqualTo("acme/shop");
        assertThat(result.graph().commitSha()).isEqualTo(SampleRepos.SHA);
        assertThat(result.graph().generatedAt()).isEqualTo(CLOCK.instant());
        assertThat(result.graph().nodes()).hasSize(18);
        assertThat(result.stats().attempts()).isEqualTo(1);
        assertThat(result.stats().provider()).isEqualTo("fake");
        assertThat(result.stats().inputTokens()).isEqualTo(1000);
        assertThat(result.stats().excerpts()).isPositive();

        var request = llm.requests().getFirst();
        assertThat(request.responseSchema()).isEqualTo(CODEC.draftSchema());
        assertThat(request.prompt()).contains("<fact-sheet>").contains("<excerpt path=").doesNotContain("s3cr3t-do-not-leak");
        assertThat(request.maxOutputTokens()).isEqualTo(LlmBudget.defaults().maxOutputTokens());
    }

    @Test
    void repairsSchemaErrorsWithFocusedFeedback() {
        var llm = new FakeLlm().thenAnswer("Sorry, here you go: {\"nodes\": []}").thenAnswer(FakeLlm.shopDraft());

        var result = service(llm, LlmBudget.defaults()).generate(facts, snapshot);

        assertThat(result.stats().attempts()).isEqualTo(2);
        String repair = llm.requests().get(1).prompt();
        assertThat(repair).contains("YOUR PREVIOUS RESPONSE:").contains("{\"nodes\": []}").contains("- schema: ");
    }

    @Test
    void repairsSemanticErrors() {
        var llm = new FakeLlm().thenAnswer(withInventedPath()).thenAnswer(FakeLlm.shopDraft());

        var result = service(llm, LlmBudget.defaults()).generate(facts, snapshot);

        assertThat(result.stats().attempts()).isEqualTo(2);
        assertThat(llm.requests().get(1).prompt()).contains("unknown-path: Node 'inventory-service' cites paths")
                .contains("inventory-service/Invented.java");
    }

    @Test
    void givesUpAfterTwoRepairs() {
        var llm = new FakeLlm().thenAnswer(withInventedPath());

        assertThatThrownBy(() -> service(llm, LlmBudget.defaults()).generate(facts, snapshot))
                .isInstanceOfSatisfying(ModelGenerationException.class, e -> {
                    assertThat(e.attempts()).isEqualTo(3);
                    assertThat(e.errors()).singleElement().asString().startsWith("unknown-path");
                });
        assertThat(llm.requests()).hasSize(3);
    }

    @Test
    void respectsConfiguredRepairCount() {
        var llm = new FakeLlm().thenAnswer("not json");

        assertThatThrownBy(() -> service(llm, new LlmBudget(60_000, 8_000, 250_000, 20_000, 0)).generate(facts, snapshot))
                .isInstanceOf(ModelGenerationException.class);
        assertThat(llm.requests()).hasSize(1);
    }

    @Test
    void shrinksExcerptsToFitInputBudget() {
        var llm = new FakeLlm().thenAnswer(FakeLlm.shopDraft());
        var generous = service(new FakeLlm().thenAnswer(FakeLlm.shopDraft()), LlmBudget.defaults()).generate(facts, snapshot);
        int limit = generous.stats().estimatedInputTokens() - 800;

        var tight = service(llm, new LlmBudget(limit, 8_000, 250_000, 20_000, 2)).generate(facts, snapshot);

        assertThat(tight.stats().excerpts()).isLessThan(generous.stats().excerpts());
        assertThat(tight.stats().estimatedInputTokens()).isLessThanOrEqualTo(limit);
    }

    @Test
    void refusesToCallWhenFactsAloneExceedBudget() {
        var llm = new FakeLlm().thenAnswer(FakeLlm.shopDraft());

        assertThatThrownBy(() -> service(llm, new LlmBudget(500, 8_000, 250_000, 20_000, 2)).generate(facts, snapshot))
                .isInstanceOf(ModelGenerationException.class)
                .hasMessageContaining("ARCHLENS_LLM_MAX_INPUT_TOKENS");
        assertThat(llm.requests()).isEmpty();
    }

    @Test
    void totalBudgetStopsRepairsEarly() {
        var llm = new FakeLlm().thenAnswer("not json");
        // enough for one attempt (~prompt + 8k output) but not a second one
        var first = service(new FakeLlm().thenAnswer(FakeLlm.shopDraft()), LlmBudget.defaults()).generate(facts, snapshot);
        int oneAttempt = first.stats().estimatedInputTokens() + 8_000 + 500;

        assertThatThrownBy(() -> service(llm, new LlmBudget(60_000, 8_000, oneAttempt, 20_000, 2)).generate(facts, snapshot))
                .hasMessageContaining("Token budget");
        assertThat(llm.requests()).hasSize(1);
    }

    @Test
    void retriesTransientProviderErrorOnceWithoutUsingARepair() {
        var llm = new FakeLlm().thenFail(new LlmException("timeout", true)).thenAnswer(FakeLlm.shopDraft());

        var result = service(llm, LlmBudget.defaults()).generate(facts, snapshot);

        assertThat(result.stats().attempts()).isEqualTo(1);
        assertThat(llm.requests()).hasSize(2);
    }

    @Test
    void nonRetryableProviderErrorPropagates() {
        var llm = new FakeLlm().thenFail(new LlmException("bad key", false));

        assertThatThrownBy(() -> service(llm, LlmBudget.defaults()).generate(facts, snapshot))
                .isInstanceOf(LlmException.class).hasMessage("bad key");
    }
}
