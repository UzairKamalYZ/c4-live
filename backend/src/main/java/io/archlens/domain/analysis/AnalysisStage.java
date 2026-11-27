package io.archlens.domain.analysis;

/** Pipeline stages in execution order; streamed to the UI as progress events. */
public enum AnalysisStage {
    INGEST,
    ANALYZE,
    LLM,
    VALIDATE,
    COMPILE
}
