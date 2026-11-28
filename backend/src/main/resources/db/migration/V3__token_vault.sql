-- Phase 7: GitHub tokens for webhook re-analysis of private repos, AES-256-GCM encrypted
-- (never stored when ARCHLENS_TOKEN_ENCRYPTION_KEY is not configured).
ALTER TABLE repository ADD COLUMN encrypted_token TEXT;
ALTER TABLE repository ADD COLUMN token_updated_at TIMESTAMPTZ;
