package io.archlens.adapter.in.web;

import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.model.C4Graph;
import io.archlens.domain.model.GenerationStats;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

final class AnalysisDtos {

    private AnalysisDtos() {
    }

    record StartAnalysisRequest(
            @NotBlank @Size(max = 300) String repoUrl,
            @Size(max = 500) String token,
            Boolean force) {

        @Override
        public String toString() {
            return "StartAnalysisRequest[repoUrl=" + repoUrl + ", token=" + (token == null ? "none" : "****")
                    + ", force=" + force + "]";
        }
    }

    record StartAnalysisResponse(String analysisId) {
    }

    /** A diagram the UI can render directly (Mermaid source; sanitise the SVG client-side). */
    record ViewDto(String key, String kind, String title, String mermaid) {
    }

    record AnalysisResponse(
            String id,
            String repo,
            String status,
            String stage,
            String commitSha,
            String failureReason,
            Instant createdAt,
            Instant finishedAt,
            boolean fromCache,
            C4Graph graph,
            GenerationStats generation,
            List<ViewDto> views,
            List<String> analysisWarnings) {

        static AnalysisResponse from(Analysis a) {
            return new AnalysisResponse(
                    a.id().toString(),
                    a.repo().toString(),
                    a.status().name(),
                    a.currentStage().map(Enum::name).orElse(null),
                    a.commitSha().orElse(null),
                    a.failureReason().orElse(null),
                    a.createdAt(),
                    a.finishedAt().orElse(null),
                    a.fromCache(),
                    a.graph().orElse(null),
                    a.generationStats().orElse(null),
                    a.artifacts().map(art -> art.views().stream()
                            .map(v -> new ViewDto(v.key(), v.kind().name(), v.title(), art.mermaidView(v.key()).orElse(null)))
                            .toList()).orElse(List.of()),
                    a.facts().map(f -> f.warnings()).orElse(List.of()));
        }
    }
}
