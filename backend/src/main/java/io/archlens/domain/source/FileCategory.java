package io.archlens.domain.source;

/** Kinds of files ingest cares about, in fetch-priority order (first = most important). */
public enum FileCategory {
    BUILD,
    README,
    CONTAINER,
    ORCHESTRATION,
    APP_CONFIG,
    API_SPEC,
    IAC,
    SOURCE
}
