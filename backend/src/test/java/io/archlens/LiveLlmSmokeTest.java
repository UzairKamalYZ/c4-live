package io.archlens;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.archlens.adapter.out.analysis.DefaultExtractors;
import io.archlens.adapter.out.json.JacksonC4JsonCodec;
import io.archlens.adapter.out.llm.ClaudeCli;
import io.archlens.application.service.ModelGenerationService;
import io.archlens.application.service.StaticAnalysisService;
import io.archlens.domain.model.WireValue;
import io.archlens.domain.prompt.LlmBudget;
import io.archlens.testsupport.SampleRepos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Opt-in smoke test against a REAL model through the local Claude CLI. Costs money, so it only
 * runs when ARCHLENS_LIVE_LLM=claude-cli is set. Never part of CI.
 *
 * <pre>ARCHLENS_LIVE_LLM=claude-cli ./mvnw test -Dtest=LiveLlmSmokeTest</pre>
 */
@EnabledIfEnvironmentVariable(named = "ARCHLENS_LIVE_LLM", matches = "claude-cli")
class LiveLlmSmokeTest {

    @Test
    void realModelProducesValidC4GraphForSampleRepo() throws Exception {
        var json = new ObjectMapper();
        var snapshot = SampleRepos.snapshot("shop");
        var facts = new StaticAnalysisService(DefaultExtractors.all(json)).analyze(snapshot);
        var llm = ClaudeCli.create(System.getenv().getOrDefault("ARCHLENS_CLAUDE_CLI", "claude"), List.of(),
                System.getenv().getOrDefault("ARCHLENS_LLM_MODEL", ""), Duration.ofMinutes(10), json);
        var service = new ModelGenerationService(llm, new JacksonC4JsonCodec(json), LlmBudget.defaults(), Clock.systemUTC());

        var result = service.generate(facts, snapshot);

        var out = new ObjectMapper().registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).enable(SerializationFeature.INDENT_OUTPUT)
                .registerModule(new SimpleModule().addSerializer(WireValue.class,
                        new com.fasterxml.jackson.databind.JsonSerializer<>() {
                            @Override
                            public void serialize(WireValue v, com.fasterxml.jackson.core.JsonGenerator g,
                                                  com.fasterxml.jackson.databind.SerializerProvider p) throws java.io.IOException {
                                g.writeString(v.wire());
                            }
                        }));
        Path file = Path.of("target/live/shop-graph.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, out.writeValueAsString(result.graph()));
        System.out.println("LIVE STATS: " + result.stats());

        assertThat(result.graph().nodes()).isNotEmpty();
        assertThat(result.stats().attempts()).isBetween(1, 3);
    }
}
