package io.archlens.application.port.out;

import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.analysis.AnalysisId;

import java.util.Optional;

public interface AnalysisRepositoryPort {

    void save(Analysis analysis);

    Optional<Analysis> findById(AnalysisId id);
}
