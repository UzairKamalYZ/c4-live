package io.archlens.adapter.in.web;

import io.archlens.domain.analysis.Analysis;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;

final class AnalysisDtos {

    private AnalysisDtos() {
    }

    record StartAnalysisRequest(
            @NotBlank @Size(max = 300) String repoUrl,
            @Size(max = 500) String token) {

        @Override
        public String toString() {
            return "StartAnalysisRequest[repoUrl=" + repoUrl + ", token=" + (token == null ? "none" : "****") + "]";
        }
    }

    record StartAnalysisResponse(String analysisId) {
    }

    record AnalysisResponse(
            String id,
            String repo,
            String status,
            String stage,
            String commitSha,
            String failureReason,
            Instant createdAt,
            Instant finishedAt) {

        static AnalysisResponse from(Analysis a) {
            return new AnalysisResponse(
                    a.id().toString(),
                    a.repo().toString(),
                    a.status().name(),
                    a.currentStage().map(Enum::name).orElse(null),
                    a.commitSha().orElse(null),
                    a.failureReason().orElse(null),
                    a.createdAt(),
                    a.finishedAt().orElse(null));
        }
    }
}
