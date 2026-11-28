package io.archlens.application.service;

import io.archlens.application.port.in.ExportAnalysisQuery;
import io.archlens.application.port.out.AnalysisRepositoryPort;
import io.archlens.domain.DomainException;
import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.model.ExportFormat;

import java.util.Objects;
import java.util.Optional;

/** Serves compiled artifacts of a completed analysis. */
public class ExportService implements ExportAnalysisQuery {

    private final AnalysisRepositoryPort analyses;

    public ExportService(AnalysisRepositoryPort analyses) {
        this.analyses = Objects.requireNonNull(analyses);
    }

    @Override
    public Optional<Export> export(AnalysisId id, String formatParam, String view) {
        ExportFormat format = ExportFormat.fromParam(formatParam);
        return analyses.findById(id).map(analysis -> export(analysis, format, view));
    }

    private Export export(Analysis analysis, ExportFormat format, String view) {
        var artifacts = analysis.artifacts().orElseThrow(() ->
                new DomainException("Analysis " + analysis.id() + " has no compiled output yet (status " + analysis.status() + ")"));
        String content;
        String suffix = "";
        if (view != null && !view.isBlank()) {
            if (format != ExportFormat.MERMAID) {
                throw new DomainException("The 'view' parameter is only supported for format=mermaid");
            }
            content = artifacts.mermaidView(view).orElseThrow(() -> new DomainException("Unknown view '" + view
                    + "'. Available: " + String.join(", ", artifacts.mermaid().keySet())));
            suffix = "-" + view.replaceAll("[^A-Za-z0-9_-]", "-");
        } else {
            content = artifacts.document(format).orElseThrow(() -> new DomainException("Format not available: " + format.param()));
        }
        String base = analysis.repo().name() + "-" + analysis.commitSha().map(s -> s.substring(0, 12)).orElse("model");
        return new Export(content, format.mediaType(), base + suffix + "." + format.extension());
    }
}
