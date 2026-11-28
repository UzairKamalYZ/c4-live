package io.archlens.adapter.out.metrics;

import io.archlens.application.port.out.AnalysisEventPublisherPort;
import io.archlens.domain.analysis.AnalysisEvent;
import io.micrometer.core.instrument.MeterRegistry;

import java.time.Duration;

/**
 * Turns pipeline events into Micrometer metrics (per-stage timing, outcomes) and forwards
 * them to the real publisher.
 */
public class MeteredEventPublisher implements AnalysisEventPublisherPort {

    private final AnalysisEventPublisherPort delegate;
    private final MeterRegistry registry;

    public MeteredEventPublisher(AnalysisEventPublisherPort delegate, MeterRegistry registry) {
        this.delegate = delegate;
        this.registry = registry;
    }

    @Override
    public void publish(AnalysisEvent event) {
        try {
            switch (event.type()) {
                case STAGE_COMPLETED -> {
                    if (event.durationMs() != null && event.stage() != null) {
                        registry.timer("archlens.analysis.stage", "stage", event.stage().name().toLowerCase())
                                .record(Duration.ofMillis(event.durationMs()));
                    }
                }
                case COMPLETED, FAILED -> registry.counter("archlens.analysis.finished", "outcome",
                        event.type().wire(), "stage", event.stage() == null ? "none" : event.stage().name().toLowerCase())
                        .increment();
                default -> { /* progress events are not metrics */ }
            }
        } finally {
            delegate.publish(event);
        }
    }
}
