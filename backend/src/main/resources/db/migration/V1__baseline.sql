-- Baseline schema. Snapshot/graph tables are filled from Phase 6.

CREATE TABLE repository (
    id            UUID PRIMARY KEY,
    repo_key      VARCHAR(200) NOT NULL UNIQUE,   -- lower-cased "owner/name"
    owner         VARCHAR(100) NOT NULL,
    name          VARCHAR(100) NOT NULL,
    default_branch VARCHAR(255),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE analysis (
    id             UUID PRIMARY KEY,
    repository_id  UUID NOT NULL REFERENCES repository(id),
    commit_sha     CHAR(40),
    status         VARCHAR(20) NOT NULL,
    current_stage  VARCHAR(20),
    failure_reason TEXT,
    created_at     TIMESTAMPTZ NOT NULL,
    finished_at    TIMESTAMPTZ
);

CREATE INDEX idx_analysis_repo_created ON analysis(repository_id, created_at DESC);

CREATE TABLE snapshot (
    repository_id  UUID NOT NULL REFERENCES repository(id),
    commit_sha     CHAR(40) NOT NULL,
    graph          JSONB NOT NULL,
    fact_sheet     JSONB NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (repository_id, commit_sha)
);
