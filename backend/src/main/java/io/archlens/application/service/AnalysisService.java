package io.archlens.application.service;

import io.archlens.application.port.in.GetAnalysisQuery;
import io.archlens.application.port.in.StartAnalysisUseCase;
import io.archlens.application.port.out.AnalysisRepositoryPort;
import io.archlens.application.port.out.TokenVaultPort;
import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.analysis.AnalysisId;
import io.archlens.domain.repo.RepoCoordinates;

import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;

/**
 * Entry point for analyses: validates input, queues the analysis and hands it to the
 * pipeline on a background executor. The token travels only in memory to that task.
 */
public class AnalysisService implements StartAnalysisUseCase, GetAnalysisQuery {

    private final AnalysisRepositoryPort analyses;
    private final Clock clock;
    private final Executor executor;
    private final AnalysisPipeline pipeline;
    private final TokenVaultPort tokens;

    public AnalysisService(AnalysisRepositoryPort analyses, Clock clock, Executor executor, AnalysisPipeline pipeline) {
        this(analyses, clock, executor, pipeline, null);
    }

    /** @param tokens where user tokens are remembered (encrypted) for webhook re-analysis; null = never */
    public AnalysisService(AnalysisRepositoryPort analyses, Clock clock, Executor executor, AnalysisPipeline pipeline,
                           TokenVaultPort tokens) {
        this.tokens = tokens;
        this.analyses = Objects.requireNonNull(analyses);
        this.clock = Objects.requireNonNull(clock);
        this.executor = Objects.requireNonNull(executor);
        this.pipeline = Objects.requireNonNull(pipeline);
    }

    @Override
    public AnalysisId start(StartAnalysisCommand command) {
        var repo = RepoCoordinates.fromUrl(command.repoUrl());
        var analysis = Analysis.queue(repo, clock.instant());
        analyses.save(analysis);
        var token = command.token();
        if (tokens != null && token.isPresent()) tokens.store(repo, token);
        boolean force = command.force();
        executor.execute(() -> pipeline.run(analysis.id(), token, force));
        return analysis.id();
    }

    @Override
    public Optional<Analysis> find(AnalysisId id) {
        return analyses.findById(id);
    }
}
