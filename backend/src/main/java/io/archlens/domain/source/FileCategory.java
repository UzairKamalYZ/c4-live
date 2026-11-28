package io.archlens.domain.source;

/** Kinds of files ingest cares about, in fetch-priority order (first = most important). */
public enum FileCategory {
    /** archlens.yml: drift rules for this repository */
    ARCHLENS_CONFIG,
    BUILD,
    README,
    CONTAINER,
    ORCHESTRATION,
    APP_CONFIG,
    API_SPEC,
    IAC,
    SOURCE
}
