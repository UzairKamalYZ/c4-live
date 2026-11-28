# ArchLens

Living C4 architecture maps for GitHub repositories: paste a repo URL, get Context / Container /
Component diagrams grounded in file-path evidence, drift violations against your architecture rules,
and a per-commit history with diffs.

> Status: **Phase 3: ingest, static analysis and LLM modelling work end to end** (compilers and UI follow).
> See [`docs/PLAN.md`](docs/PLAN.md) for the roadmap.

## Quick start

```bash
cp .env.example .env          # pick an LLM provider; claude-cli needs the backend on the host (below)
docker compose up --build
```

- UI: http://localhost:3000
- API: http://localhost:8080 (`/actuator/health`, `/actuator/prometheus`)

## Analyse a repo with your local Claude CLI

```bash
docker compose up -d postgres redis
(cd backend && ./mvnw spring-boot:run)          # ARCHLENS_LLM_PROVIDER defaults to claude-cli
curl -s -XPOST localhost:8080/api/analyses -H 'content-type: application/json' \
     -d '{"repoUrl":"https://github.com/spring-projects/spring-petclinic"}'
curl -s localhost:8080/api/analyses/<analysisId> | jq '.status, .generation, .graph.nodes[].id'
```

Other providers (Ollama, OpenAI-compatible, Anthropic API, any CLI): [`docs/llm-providers.md`](docs/llm-providers.md).

## Development

```bash
docker compose up -d postgres redis
(cd backend && ./mvnw spring-boot:run)
(cd frontend && npm ci && npm run dev)   # http://localhost:5173
```

Tests: `(cd backend && ./mvnw verify)` and `(cd frontend && npm test)`.

Architecture and conventions: [`CLAUDE.md`](CLAUDE.md).
