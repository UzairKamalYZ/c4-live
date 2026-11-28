-- Phase 6: per-commit snapshots (SHA cache + history) and durable analyses.

ALTER TABLE analysis ADD COLUMN from_cache BOOLEAN NOT NULL DEFAULT FALSE;
-- compiled output of this analysis (views, documents, Mermaid per view)
ALTER TABLE analysis ADD COLUMN artifacts JSONB;

ALTER TABLE snapshot ADD COLUMN branch VARCHAR(255);
ALTER TABLE snapshot ADD COLUMN analysis_id UUID;
ALTER TABLE snapshot ADD COLUMN generation JSONB;
ALTER TABLE snapshot ALTER COLUMN fact_sheet DROP NOT NULL;

CREATE INDEX idx_snapshot_repo_created ON snapshot(repository_id, created_at DESC);
