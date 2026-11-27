package io.archlens.application.service;

import io.archlens.application.port.in.GetAnalysisQuery;
import io.archlens.application.port.in.StartAnalysisUseCase;
import io.archlens.application.port.out.AnalysisRepositoryPort;
import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.repo.RepoCoordinates;

import java.time.Clock;
import java.util.Objects;
import java.util.Optional;

/**
 * Entry point for analyses. In Phase 1 it only validates input and queues the analysis;
 * the pipeline (ingest → analyze → llm → validate → compile) is wired in later phases.
 */
public class AnalysisService implements StartAnalysisUseCase, GetAnalysisQuery {

    private final AnalysisRepositoryPort analyses;
    private final Clock clock;

    public AnalysisService(AnalysisRepositoryPort analyses, Clock clock) {
        this.analyses = Objects.requireNonNull(analyses);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    public AnalysisId start(StartAnalysisCommand command) {
        var repo = RepoCoordinates.fromUrl(command.repoUrl());
        var analysis = Analysis.queue(repo, clock.instant());
        analyses.save(analysis);
        return analysis.id();
    }

    @Override
    public Optional<Analysis> find(AnalysisId id) {
        return analyses.findById(id);
    }
}
