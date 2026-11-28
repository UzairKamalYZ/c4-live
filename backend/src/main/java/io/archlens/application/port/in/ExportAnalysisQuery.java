package io.archlens.application.port.in;

import io.archlens.domain.analysis.AnalysisId;

import java.util.Optional;

public interface ExportAnalysisQuery {

    /**
     * @param format "mermaid" | "structurizr" | "plantuml" | "md"
     * @param view   optional view key (Mermaid only), e.g. "context", "components:order-service"
     * @return empty if the analysis does not exist
     * @throws io.archlens.domain.DomainException for an unknown format/view or an analysis not yet completed
     */
    Optional<Export> export(AnalysisId id, String format, String view);

    record Export(String content, String mediaType, String filename) {
    }
}
