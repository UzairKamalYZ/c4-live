package io.archlens.application.port.in;

import io.archlens.domain.analysis.AnalysisEvent;
import io.archlens.domain.analysis.AnalysisId;

import java.util.Optional;
import java.util.function.Consumer;

/** Live progress of an analysis: past events are replayed first, then new ones as they happen. */
public interface AnalysisEventsQuery {

    /**
     * @return empty if the analysis does not exist. The listener is called synchronously with
     * the history, then from the pipeline thread; after a terminal event no more calls follow.
     */
    Optional<Subscription> subscribe(AnalysisId id, Consumer<AnalysisEvent> listener);

    interface Subscription extends AutoCloseable {
        @Override
        void close();
    }
}
