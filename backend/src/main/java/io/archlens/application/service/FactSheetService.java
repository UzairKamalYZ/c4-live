package io.archlens.application.service;

import io.archlens.application.port.out.SourceRepositoryPort;
import io.archlens.domain.facts.FactSheet;
import io.archlens.domain.repo.AccessToken;
import io.archlens.domain.repo.RepoCoordinates;
import io.archlens.domain.source.HeadCommit;
import io.archlens.domain.source.IngestLimits;
import io.archlens.domain.source.SourceSnapshot;

import java.util.Objects;

/** Pipeline stages 1–3: ingest (GitHub) then static analysis → FactSheet. */
public class FactSheetService {

    private final SourceRepositoryPort source;
    private final StaticAnalysisService analysis;
    private final IngestLimits limits;

    public FactSheetService(SourceRepositoryPort source, StaticAnalysisService analysis, IngestLimits limits) {
        this.source = Objects.requireNonNull(source);
        this.analysis = Objects.requireNonNull(analysis);
        this.limits = Objects.requireNonNull(limits);
    }

    public SourceSnapshot ingest(RepoCoordinates repo, AccessToken token) {
        return source.fetch(repo, token, limits);
    }

    public HeadCommit resolveHead(RepoCoordinates repo, AccessToken token) {
        return source.resolveHead(repo, token);
    }

    public SourceSnapshot ingest(RepoCoordinates repo, AccessToken token, HeadCommit head) {
        return source.fetch(repo, token, limits, head);
    }

    public FactSheet analyze(SourceSnapshot snapshot) {
        return analysis.analyze(snapshot);
    }

    public FactSheet extract(RepoCoordinates repo, AccessToken token) {
        return analyze(ingest(repo, token));
    }
}
