package io.archlens.application.port.in;

import io.archlens.domain.analysis.Analysis;
import io.archlens.domain.analysis.AnalysisId;

import java.util.Optional;

public interface GetAnalysisQuery {

    Optional<Analysis> find(AnalysisId id);
}
