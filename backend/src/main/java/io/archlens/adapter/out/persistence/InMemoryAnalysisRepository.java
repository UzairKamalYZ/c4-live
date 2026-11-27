package io.archlens.adapter.out.persistence;

import io.archlens.application.port.out.AnalysisRepositoryPort;
import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.analysis.AnalysisId;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Temporary adapter until the Postgres adapter lands in Phase 6. */
public class InMemoryAnalysisRepository implements AnalysisRepositoryPort {

    private final Map<AnalysisId, Analysis> store = new ConcurrentHashMap<>();

    @Override
    public void save(Analysis analysis) {
        store.put(analysis.id(), analysis);
    }

    @Override
    public Optional<Analysis> findById(AnalysisId id) {
        return Optional.ofNullable(store.get(id));
    }
}
