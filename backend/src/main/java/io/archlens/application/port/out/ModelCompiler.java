package io.archlens.application.port.out;

import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.model.C4Graph;
import io.archlens.domain.model.C4View;
import io.archlens.domain.model.ExportFormat;
import io.archlens.domain.model.GenerationStats;
import io.archlens.domain.model.SourceLinks;

import java.util.List;
import java.util.Map;

/** Deterministic C4 graph → text compiler for one output format (never an LLM). */
public interface ModelCompiler {

    ExportFormat format();

    Compiled compile(CompileInput input);

    /**
     * @param facts optional (null) — used by the report for context
     * @param stats optional (null) — provenance in the report
     */
    record CompileInput(C4Graph graph, List<C4View> views, SourceLinks links, FactSheet facts, GenerationStats stats) {
    }

    /** @param views per-view sources where the format needs one file per diagram (Mermaid) */
    record Compiled(String document, Map<String, String> views) {
        public Compiled {
            views = views == null ? Map.of() : views;
        }
    }
}
