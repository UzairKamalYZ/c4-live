package io.archlens.application.service;

import io.archlens.adapter.out.compiler.DefaultCompilers;
import io.archlens.adapter.out.persistence.InMemoryAnalysisRepository;
import io.archlens.application.port.out.ModelCompiler;
import io.archlens.domain.DomainException;
import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.analysis.AnalysisStage;
import io.archlens.domain.model.ExportFormat;
import io.archlens.domain.repo.RepoCoordinates;
import io.archlens.testsupport.Graphs;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExportServiceTest {

    private final InMemoryAnalysisRepository repository = new InMemoryAnalysisRepository();
    private final ExportService exports = new ExportService(repository);
    private final ModelCompilationService compilation = new ModelCompilationService(DefaultCompilers.all());

    private Analysis completed() {
        var graph = Graphs.shop();
        var analysis = Analysis.queue(new RepoCoordinates("acme", "shop"), Instant.EPOCH);
        analysis.pinCommit(graph.commitSha());
        for (var stage : AnalysisStage.values()) analysis.enterStage(stage);
        analysis.attachModel(graph, null);
        analysis.attachArtifacts(compilation.compile(graph, null, null));
        analysis.complete(Instant.EPOCH);
        repository.save(analysis);
        return analysis;
    }

    @Test
    void compilationProducesEveryFormatAndMermaidPerView() {
        var artifacts = compilation.compile(Graphs.shop(), null, null);

        assertThat(artifacts.documents()).containsOnlyKeys(ExportFormat.values());
        assertThat(artifacts.mermaid()).containsOnlyKeys(artifacts.views().stream().map(v -> v.key()).toList());
        assertThat(artifacts.document(ExportFormat.STRUCTURIZR)).hasValueSatisfying(d -> assertThat(d).startsWith("workspace"));
    }

    @Test
    void rejectsDuplicateCompilers() {
        var compilers = new java.util.ArrayList<ModelCompiler>(DefaultCompilers.all());
        compilers.add(DefaultCompilers.all().getFirst());
        assertThatThrownBy(() -> new ModelCompilationService(compilers)).hasMessageContaining("Duplicate");
    }

    @Test
    void exportsEachFormatWithFilenameAndMediaType() {
        var analysis = completed();

        var md = exports.export(analysis.id(), "md", null).orElseThrow();
        assertThat(md.mediaType()).isEqualTo("text/markdown");
        assertThat(md.filename()).isEqualTo("shop-0123456789ab.md");
        assertThat(md.content()).startsWith("# Architecture of acme/shop");

        for (String format : List.of("mermaid", "structurizr", "plantuml", "PLANTUML")) {
            assertThat(exports.export(analysis.id(), format, null)).isPresent();
        }
        assertThat(exports.export(analysis.id(), "plantuml", null).orElseThrow().filename()).endsWith(".puml");
    }

    @Test
    void exportsSingleMermaidView() {
        var analysis = completed();

        var view = exports.export(analysis.id(), "mermaid", "components:order-service").orElseThrow();

        assertThat(view.content()).startsWith("C4Component");
        assertThat(view.filename()).isEqualTo("shop-0123456789ab-components-order-service.mmd");
    }

    @Test
    void validatesFormatAndView() {
        var analysis = completed();

        assertThatThrownBy(() -> exports.export(analysis.id(), "svg", null))
                .isInstanceOf(DomainException.class).hasMessageContaining("mermaid, structurizr, plantuml, md");
        assertThatThrownBy(() -> exports.export(analysis.id(), "mermaid", "nope"))
                .hasMessageContaining("Available: context, containers:acme-shop");
        assertThatThrownBy(() -> exports.export(analysis.id(), "md", "context"))
                .hasMessageContaining("only supported for format=mermaid");
    }

    @Test
    void unknownAnalysisIsEmptyAndUnfinishedIsAnError() {
        assertThat(exports.export(AnalysisId.newId(), "md", null)).isEmpty();

        var queued = Analysis.queue(new RepoCoordinates("acme", "shop"), Instant.EPOCH);
        repository.save(queued);
        assertThatThrownBy(() -> exports.export(queued.id(), "md", null)).hasMessageContaining("no compiled output yet");
    }
}
