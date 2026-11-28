package io.archlens.application.port.out;

import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.model.C4Draft;

import java.util.List;
import java.util.Optional;

/** JSON concerns kept out of the core: serialising facts, the output schema, parsing LLM output. */
public interface C4JsonCodecPort {

    /** Compact, deterministic JSON of the fact sheet (prompt input). */
    String toJson(FactSheet facts);

    /** JSON Schema (2020-12) the LLM output must satisfy. */
    String draftSchema();

    /**
     * Extracts the JSON object from raw LLM text (tolerating code fences / chatter around it),
     * validates it against {@link #draftSchema()} and maps it to the domain.
     */
    ParseResult parseDraft(String llmText);

    record ParseResult(Optional<C4Draft> draft, List<String> errors) {
        public ParseResult {
            errors = List.copyOf(errors);
        }

        public static ParseResult ok(C4Draft draft) {
            return new ParseResult(Optional.of(draft), List.of());
        }

        public static ParseResult failed(List<String> errors) {
            return new ParseResult(Optional.empty(), errors);
        }
    }
}
