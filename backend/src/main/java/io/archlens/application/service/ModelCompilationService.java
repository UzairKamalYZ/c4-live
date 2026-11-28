package io.archlens.application.service;

import io.archlens.application.port.out.ModelCompiler;
import io.archlens.application.port.out.ModelCompiler.CompileInput;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.model.C4Graph;
import io.archlens.domain.model.C4Views;
import io.archlens.domain.model.ExportFormat;
import io.archlens.domain.model.GenerationStats;
import io.archlens.domain.model.ModelArtifacts;
import io.archlens.domain.model.SourceLinks;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pipeline stage "compile": validated graph → views → every output format. Pure and deterministic. */
public class ModelCompilationService {

    private final List<ModelCompiler> compilers;

    public ModelCompilationService(List<ModelCompiler> compilers) {
        this.compilers = List.copyOf(compilers);
        var formats = compilers.stream().map(ModelCompiler::format).toList();
        if (formats.stream().distinct().count() != formats.size()) {
            throw new IllegalArgumentException("Duplicate compiler for a format: " + formats);
        }
    }

    public ModelArtifacts compile(C4Graph graph, FactSheet facts, GenerationStats stats) {
        var views = C4Views.of(graph);
        var input = new CompileInput(graph, views, SourceLinks.of(graph), facts, stats);
        Map<ExportFormat, String> documents = new EnumMap<>(ExportFormat.class);
        Map<String, String> mermaid = new LinkedHashMap<>();
        for (ModelCompiler compiler : compilers) {
            var compiled = compiler.compile(input);
            documents.put(compiler.format(), compiled.document());
            if (compiler.format() == ExportFormat.MERMAID) mermaid.putAll(compiled.views());
        }
        var infos = views.stream().map(v -> new ModelArtifacts.ViewInfo(v.key(), v.kind(), v.title())).toList();
        return new ModelArtifacts(infos, documents, mermaid);
    }
}
