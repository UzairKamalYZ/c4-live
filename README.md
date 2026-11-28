# ArchLens

Living C4 architecture maps for GitHub repositories: paste a repo URL, get Context / Container /
Component diagrams grounded in file-path evidence, drift violations against your architecture rules,
and a per-commit history with diffs.

> Status: **all 7 phases done**: paste a repo URL, watch the pipeline live, browse L1/L2/L3 diagrams, see
> architecture drift (rules configurable with [`archlens.yml`](docs/archlens-yml.md)), export Mermaid / Structurizr /
> PlantUML / Markdown, and compare commits on the History page. Models are stored per commit (no repeat LLM calls),
> and a GitHub push webhook keeps the map current.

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

History: `GET /api/repos/<owner>/<repo>/history`, diff: `GET /api/repos/<owner>/<repo>/diff?from=<sha>&to=<sha>`
(SHA prefixes of ≥ 7 chars work). UI: `/repos/<owner>/<repo>/history`.

![History diff](docs/examples/ui-history-diff.png)

Exports: `GET /api/analyses/<id>/export?format=mermaid|structurizr|plantuml|md` (Mermaid also takes
`&view=context|containers:<system>|components:<container>`). See [`docs/examples/`](docs/examples/) for real output.

Drift rules and the GitHub webhook: [`docs/archlens-yml.md`](docs/archlens-yml.md).

![Drift panel](docs/examples/ui-drift.png)

Other providers (Ollama, OpenAI-compatible, Anthropic API, any CLI): [`docs/llm-providers.md`](docs/llm-providers.md).

## Development

```bash
docker compose up -d postgres redis
(cd backend && ./mvnw spring-boot:run)
(cd frontend && npm ci && npm run dev)   # http://localhost:5173
# reached through a domain? ARCHLENS_ALLOWED_HOSTS=c4.example.com npm run dev
```

Tests: `(cd backend && ./mvnw verify)` and `(cd frontend && npm test)`.
Full stack without GitHub or LLM costs: [`docs/offline-demo.md`](docs/offline-demo.md).

Architecture and conventions: [`CLAUDE.md`](CLAUDE.md).
