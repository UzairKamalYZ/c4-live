# ArchLens

Living C4 architecture maps for GitHub repositories: paste a repo URL, get Context / Container /
Component diagrams grounded in file-path evidence, drift violations against your architecture rules,
and a per-commit history with diffs.

> Status: **Phases 1–5 done**: paste a repo URL in the UI, watch the pipeline live, browse L1/L2/L3 diagrams and
> export Mermaid / Structurizr / PlantUML / Markdown. Persistence/history and drift rules come next.

![ArchLens containers view](docs/examples/ui-containers.png)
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

Exports: `GET /api/analyses/<id>/export?format=mermaid|structurizr|plantuml|md` (Mermaid also takes
`&view=context|containers:<system>|components:<container>`). See [`docs/examples/`](docs/examples/) for real output.

Other providers (Ollama, OpenAI-compatible, Anthropic API, any CLI): [`docs/llm-providers.md`](docs/llm-providers.md).

## Development

```bash
docker compose up -d postgres redis
(cd backend && ./mvnw spring-boot:run)
(cd frontend && npm ci && npm run dev)   # http://localhost:5173
```

Tests: `(cd backend && ./mvnw verify)` and `(cd frontend && npm test)`.
Full stack without GitHub or LLM costs: [`docs/offline-demo.md`](docs/offline-demo.md).

Architecture and conventions: [`CLAUDE.md`](CLAUDE.md).
