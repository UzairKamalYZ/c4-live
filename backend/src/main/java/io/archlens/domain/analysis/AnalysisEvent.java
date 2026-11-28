package io.archlens.domain.analysis;

import java.time.Instant;
import java.util.Objects;

/**
 * Progress of one analysis, streamed to the UI (SSE) and used for per-stage metrics.
 *
 * @param stage      the stage concerned (null for SNAPSHOT of a queued analysis)
 * @param durationMs set on STAGE_COMPLETED
 */
public record AnalysisEvent(AnalysisId analysisId, Type type, AnalysisStage stage, String message, Instant at,
                            Long durationMs) {

    public enum Type {
        STAGE_STARTED("stage-started"),
        STAGE_COMPLETED("stage-completed"),
        PROGRESS("progress"),
        COMPLETED("completed"),
        FAILED("failed");

        private final String wire;

        Type(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }

        public boolean isTerminal() {
            return this == COMPLETED || this == FAILED;
        }
    }

    public AnalysisEvent {
        Objects.requireNonNull(analysisId, "analysisId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(at, "at");
        message = message == null ? "" : message;
    }
}
