package io.archlens.application.service;

import io.archlens.application.port.out.DriftConfigPort;
import io.archlens.domain.drift.DriftConfig;
import io.archlens.domain.drift.DriftEngine;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.model.C4;
import io.archlens.domain.model.C4Graph;
import io.archlens.domain.source.FileSelector;
import io.archlens.domain.source.SourceSnapshot;

import java.util.List;
import java.util.Objects;

/** Evaluates drift rules (defaults + the repo's archlens.yml at this commit). */
public class DriftService {

    private final DriftConfigPort configs;

    public DriftService(DriftConfigPort configs) {
        this.configs = Objects.requireNonNull(configs);
    }

    public DriftConfig configFor(SourceSnapshot source) {
        if (source != null) {
            for (String path : FileSelector.ARCHLENS_CONFIG_FILES) {
                var content = source.content(path);
                if (content.isPresent()) return configs.parse(content.get(), path);
            }
        }
        return DriftConfig.defaults();
    }

    public List<C4.Violation> evaluate(C4Graph graph, FactSheet facts, SourceSnapshot source) {
        return DriftEngine.evaluate(graph, facts, configFor(source));
    }
}
