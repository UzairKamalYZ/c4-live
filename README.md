# ArchLens

Living C4 architecture maps for GitHub repositories: paste a repo URL, get Context / Container /
Component diagrams grounded in file-path evidence, drift violations against your architecture rules,
and a per-commit history with diffs.

> Status: **Phase 1 — skeleton.** See [`docs/PLAN.md`](docs/PLAN.md) for the roadmap.

## Quick start

```bash
cp .env.example .env          # add ANTHROPIC_API_KEY when Phase 3 lands
docker compose up --build
```

- UI: http://localhost:3000
- API: http://localhost:8080 (`/actuator/health`, `/actuator/prometheus`)

## Development

```bash
docker compose up -d postgres redis
(cd backend && ./mvnw spring-boot:run)
(cd frontend && npm ci && npm run dev)   # http://localhost:5173
```

Tests: `(cd backend && ./mvnw verify)` and `(cd frontend && npm test)`.

Architecture and conventions: [`CLAUDE.md`](CLAUDE.md).
