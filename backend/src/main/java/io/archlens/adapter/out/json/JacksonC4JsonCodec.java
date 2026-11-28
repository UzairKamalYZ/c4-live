package io.archlens.adapter.out.json;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import io.archlens.application.port.out.C4JsonCodecPort;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.model.C4;
import io.archlens.domain.model.C4Draft;
import io.archlens.domain.model.WireValue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Jackson + networknt JSON Schema implementation of the codec port. */
public class JacksonC4JsonCodec implements C4JsonCodecPort {

    public static final String DRAFT_SCHEMA = "/schema/c4-draft.schema.json";
    public static final String GRAPH_SCHEMA = "/schema/c4-graph.schema.json";
    private static final int MAX_REPORTED_ERRORS = 30;

    private final ObjectMapper json;
    private final String draftSchemaText;
    private final JsonSchema draftSchema;

    public JacksonC4JsonCodec(ObjectMapper json) {
        this.json = json;
        this.draftSchemaText = resource(DRAFT_SCHEMA);
        this.draftSchema = schema(draftSchemaText);
    }

    @Override
    public String toJson(FactSheet facts) {
        try {
            return json.writeValueAsString(facts);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Fact sheet not serializable", e);
        }
    }

    @Override
    public String draftSchema() {
        return draftSchemaText;
    }

    @Override
    public ParseResult parseDraft(String llmText) {
        String candidate = extractJsonObject(llmText);
        if (candidate == null) {
            return ParseResult.failed(List.of("schema: Response contains no JSON object. Return only the JSON object."));
        }
        JsonNode root;
        try {
            root = json.readTree(candidate);
        } catch (JsonProcessingException e) {
            return ParseResult.failed(List.of("schema: Response is not valid JSON: " + e.getOriginalMessage()));
        }
        var messages = draftSchema.validate(root).stream()
                .sorted(Comparator.comparing(ValidationMessage::getInstanceLocation, Comparator.comparing(Object::toString))
                        .thenComparing(ValidationMessage::getMessage))
                .map(m -> "schema: " + m.getMessage())
                .distinct()
                .limit(MAX_REPORTED_ERRORS)
                .toList();
        if (!messages.isEmpty()) return ParseResult.failed(messages);
        return ParseResult.ok(toDraft(root));
    }

    /**
     * Tolerates what CLIs and chat models commonly wrap around JSON: code fences, a
     * preamble sentence, trailing remarks. Takes the outermost {...} block.
     */
    static String extractJsonObject(String text) {
        if (text == null) return null;
        String t = text.strip();
        if (t.startsWith("```")) {
            int firstNewline = t.indexOf('\n');
            int closing = t.lastIndexOf("```");
            if (firstNewline > 0 && closing > firstNewline) t = t.substring(firstNewline + 1, closing).strip();
        }
        int start = t.indexOf('{');
        int end = t.lastIndexOf('}');
        return start >= 0 && end > start ? t.substring(start, end + 1) : null;
    }

    private static C4Draft toDraft(JsonNode root) {
        var nodes = new ArrayList<C4.Node>();
        for (JsonNode n : root.path("nodes")) {
            nodes.add(new C4.Node(
                    n.path("id").asText(),
                    n.path("name").asText(),
                    WireValue.fromWire(C4.Level.class, n.path("level").asText()),
                    WireValue.fromWire(C4.NodeType.class, n.path("type").asText()),
                    n.path("parent").isNull() ? null : n.path("parent").asText(),
                    textOrNull(n.path("tech")),
                    textOrNull(n.path("description")),
                    strings(n.path("paths"))));
        }
        var edges = new ArrayList<C4.Edge>();
        for (JsonNode e : root.path("edges")) {
            edges.add(new C4.Edge(
                    e.path("from").asText(),
                    e.path("to").asText(),
                    WireValue.fromWire(C4.EdgeKind.class, e.path("kind").asText()),
                    textOrNull(e.path("label")),
                    strings(e.path("evidence"))));
        }
        return new C4Draft(nodes, edges, strings(root.path("unknowns")));
    }

    private static String textOrNull(JsonNode n) {
        return n.isNull() || n.isMissingNode() ? null : n.asText();
    }

    private static List<String> strings(JsonNode array) {
        var out = new ArrayList<String>();
        array.forEach(v -> out.add(v.asText()));
        return out;
    }

    static JsonSchema schema(String text) {
        return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(text);
    }

    public static String resource(String path) {
        try (InputStream in = JacksonC4JsonCodec.class.getResourceAsStream(path)) {
            if (in == null) throw new IllegalStateException("Missing classpath resource " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
