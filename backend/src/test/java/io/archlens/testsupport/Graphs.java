package io.archlens.testsupport;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.archlens.adapter.out.json.JacksonC4JsonCodec;
import io.archlens.domain.model.C4Graph;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Instant;

/** Loads public-shape graph JSON fixtures (src/test/resources/graphs) into the domain model. */
public final class Graphs {

    private static final ObjectMapper JSON = new ObjectMapper();

    private Graphs() {
    }

    /** The real model output for the "shop" fixture captured by LiveLlmSmokeTest. */
    public static C4Graph shop() {
        return load("shop-graph.json");
    }

    public static C4Graph load(String name) {
        try (InputStream in = Graphs.class.getResourceAsStream("/graphs/" + name)) {
            if (in == null) throw new IllegalArgumentException("missing graphs/" + name);
            var root = (ObjectNode) JSON.readTree(in);
            var draftJson = JSON.createObjectNode();
            draftJson.set("nodes", root.get("nodes"));
            draftJson.set("edges", root.get("edges"));
            draftJson.set("unknowns", root.get("unknowns"));
            var parsed = new JacksonC4JsonCodec(JSON).parseDraft(draftJson.toString());
            if (parsed.draft().isEmpty()) throw new IllegalStateException("fixture invalid: " + parsed.errors());
            return parsed.draft().get().toGraph(root.get("repo").asText(), root.get("commitSha").asText(),
                    Instant.parse("2026-11-28T12:00:00Z"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
