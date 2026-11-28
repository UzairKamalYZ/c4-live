package io.archlens.adapter.out.json;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import io.archlens.domain.model.C4;
import io.archlens.domain.model.WireValue;
import io.archlens.testsupport.FakeLlm;
import io.archlens.testsupport.SampleRepos;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class JacksonC4JsonCodecTest {

    private final JacksonC4JsonCodec codec = new JacksonC4JsonCodec(new ObjectMapper());

    @Test
    void parsesValidDraftIntoTypedModel() {
        var result = codec.parseDraft(FakeLlm.shopDraft());

        assertThat(result.errors()).isEmpty();
        var draft = result.draft().orElseThrow();
        assertThat(draft.nodes()).hasSize(18);
        assertThat(draft.nodes()).filteredOn(n -> n.id().equals("shipping-provider")).singleElement()
                .satisfies(n -> assertThat(n.type()).isEqualTo(C4.NodeType.EXTERNAL_SYSTEM));
        assertThat(draft.edges()).anySatisfy(e -> assertThat(e.kind()).isEqualTo(C4.EdgeKind.DEPENDS_ON));
        assertThat(draft.unknowns()).hasSize(1);
    }

    @Test
    void toleratesCodeFencesAndChatter() {
        String wrapped = "Here is the model:\n```json\n" + FakeLlm.shopDraft() + "\n```\nLet me know!";

        assertThat(codec.parseDraft(wrapped).errors()).isEmpty();
        assertThat(JacksonC4JsonCodec.extractJsonObject("```\n{\"a\":1}\n```")).isEqualTo("{\"a\":1}");
    }

    @Test
    void reportsNonJson() {
        assertThat(codec.parseDraft("I cannot do that").errors()).singleElement().asString().contains("no JSON object");
        assertThat(codec.parseDraft("{ nodes: [ }").errors()).singleElement().asString().contains("not valid JSON");
    }

    @Test
    void reportsSchemaViolationsPrecisely() {
        String bad = """
                {"nodes":[{"id":"Bad Id","name":"x","level":"L4","type":"service","parent":null,"tech":"","description":"","paths":[]}],
                 "edges":[{"from":"a","to":"b","kind":"http","label":"","evidence":["x"]}],
                 "extra": 1}
                """;

        var errors = codec.parseDraft(bad).errors();

        assertThat(errors).allMatch(e -> e.startsWith("schema: "));
        assertThat(String.join("\n", errors))
                .contains("required property 'unknowns'")
                .contains("'extra' is not defined")
                .contains("$.nodes[0].level")
                .contains("$.nodes[0].id: does not match the regex pattern")
                .contains("$.nodes[0].paths: must have at least 1")
                .contains("$.edges[0].kind");
    }

    @Test
    void serializedGraphConformsToPublicSchema() throws IOException {
        var draft = codec.parseDraft(FakeLlm.shopDraft()).draft().orElseThrow();
        var graph = draft.toGraph("acme/shop", SampleRepos.SHA, Instant.parse("2026-11-28T10:00:00Z"));
        var mapper = new ObjectMapper().registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .registerModule(wireModule());

        var tree = mapper.readTree(mapper.writeValueAsString(graph));

        var schema = JacksonC4JsonCodec.schema(JacksonC4JsonCodec.resource(JacksonC4JsonCodec.GRAPH_SCHEMA));
        assertThat(schema.validate(tree)).isEmpty();
        assertThat(tree.path("nodes").get(2).path("type").asText()).isEqualTo("external-system");
    }

    @Test
    void draftSchemaIsTheResourceFile() {
        assertThat(codec.draftSchema()).contains("\"$schema\"").contains("depends-on");
    }

    /** Same serializer the app registers in JsonConfig. */
    private static SimpleModule wireModule() {
        return new SimpleModule().addSerializer(WireValue.class, new JsonSerializer<>() {
            @Override
            public void serialize(WireValue v, JsonGenerator g, SerializerProvider p) throws IOException {
                g.writeString(v.wire());
            }
        });
    }
}
