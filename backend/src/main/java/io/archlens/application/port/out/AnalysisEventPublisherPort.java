package io.archlens.application.port.out;

import io.archlens.domain.analysis.AnalysisEvent;

/** Where the pipeline reports progress (event bus, metrics, …). Must not throw. */
public interface AnalysisEventPublisherPort {

    void publish(AnalysisEvent event);
}
