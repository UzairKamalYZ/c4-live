package io.archlens.application.service;

import io.archlens.application.port.out.FactExtractor;
import io.archlens.domain.facts.FactCollector;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.source.SourceSnapshot;

import java.util.Comparator;
import java.util.List;

/**
 * Runs every extractor over a snapshot and assembles the FactSheet. A failing extractor
 * becomes a warning instead of failing the analysis, so one odd file cannot sink a repo.
 */
public class StaticAnalysisService {

    private final List<FactExtractor> extractors;

    public StaticAnalysisService(List<FactExtractor> extractors) {
        // stable order ⇒ deterministic warnings
        this.extractors = extractors.stream().sorted(Comparator.comparing(FactExtractor::name)).toList();
    }

    public FactSheet analyze(SourceSnapshot snapshot) {
        var collector = new FactCollector(snapshot);
        for (var extractor : extractors) {
            try {
                extractor.extract(snapshot, collector);
            } catch (RuntimeException e) {
                collector.warn("Extractor '" + extractor.name() + "' failed: " + e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : ": " + e.getMessage()));
            }
        }
        return collector.build();
    }
}
