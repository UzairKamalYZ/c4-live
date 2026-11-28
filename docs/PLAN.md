# ArchLens — Delivery Plan

## Short plan

| Phase | Scope | Exit criteria |
|-------|-------|---------------|
| 1 | Skeleton: Maven backend (hexagonal packages), Vite/React frontend, Docker Compose (Postgres, Redis, backend, frontend), GitHub Actions CI, ArchUnit rules on ourselves, CLAUDE.md | `./mvnw verify` + `npm run build/test` green, `docker compose up` serves UI + `/actuator/health` |
| 2 | `SourceRepositoryPort` + GitHub REST adapter (tree, README, build/infra files, size limits, truncated trees); static analyzers (languages, frameworks, modules, JavaParser import graph, Spring annotations, REST clients, messaging, DB config) → `FactSheet` with evidence paths | Analyzer tests against `src/test/resources/sample-repos/*`; GitHub adapter tested with WireMock |
| 3 | `LlmPort` + Anthropic adapter, excerpt selector with token budget, prompt builder, JSON-schema validation + semantic validation (unique IDs, edge refs, cited paths exist, no orphans), repair loop (max 2 retries) | Validation/repair tests with `FakeLlmAdapter` |
| 4 | Deterministic compilers: Mermaid C4 (L1/L2/L3 + GitHub click links), Structurizr DSL, C4-PlantUML, Markdown report | Golden-file tests |
| 5 | Frontend: home, SSE progress, L1/L2/L3 tabs, zoom container→L3, node click → GitHub, export/copy | Vitest component tests; DOMPurify on Mermaid SVG |
| 6 | Postgres persistence per (repo, sha), SHA cache (no LLM call on hit), Redis, history + diff API and view | Testcontainers integration tests |
| 7 | Drift engine (4 built-in rules), `archlens.yml` config, webhook (HMAC-verified) re-analysis, violations panel | Rule tests per rule; webhook signature tests |

Pipeline orchestration (`AnalysisPipeline` application service) emits stage events
(`ingest → analyze → llm → validate → compile`) through an `AnalysisEventPublisherPort`,
the web adapter fans them out as SSE.

## Status
- Phase 1 ✅ skeleton
- Phase 2 ✅ ingest + static analysis → FactSheet (example: `docs/examples/shop-factsheet.json`)
- Phase 3 ✅ pluggable LLM (claude-cli default; command, ollama, openai, anthropic), excerpts + budgets,
  schema + semantic validation, repair loop; pipeline wired into `POST /api/analyses` (async).
  Live check: real Claude CLI produced a valid model of the sample repo on attempt 1 (`docs/examples/shop-graph.live.json`)
- Phase 4 ✅ deterministic compilers: Mermaid (per view, GitHub links), Structurizr DSL, C4-PlantUML, Markdown report;
  `GET /api/analyses/{id}/export?format=mermaid|structurizr|plantuml|md[&view=]` (examples in `docs/examples/`)
- Phase 5 ✅ SSE progress (`GET /api/analyses/{id}/events`, replay + heartbeats, per-stage metrics); UI with live
  steps, L1/L2/L3 tabs, container zoom, GitHub-linked elements, exports + copy Mermaid (screenshots in `docs/examples/`)
- Phase 6 ✅ Postgres persistence (analyses + per-commit snapshots), SHA cache (head lookup first, no download/LLM on
  hit), previous model as LLM baseline for stable ids, history + diff API, visual diff UI, Redis per-IP rate limit
- Phase 7 ✅ drift engine (domain independence incl. frameworks, module/package cycles, shared databases, adapters→ports,
  user `forbidden`/`ignore` rules from `archlens.yml`), violations stored per commit and diffed, drift panel with
  severity filter, forced re-analysis, HMAC-verified GitHub push webhook, AES-GCM token vault (`docs/archlens-yml.md`)

## Assumptions

1. **Single Maven module** (`backend/`) with package-level hexagonal boundaries enforced by
   ArchUnit, rather than one Maven module per layer. Simpler build; ArchUnit fails the build on violations.
2. **Domain and application layers are framework-free** (no Spring, JPA, Jackson annotations).
   Spring wiring lives in `io.archlens.config`. Use-case services are plain classes instantiated as beans there.
3. **Base package** `io.archlens`; Java 21 records for value objects.
4. **Spring Boot 3.5.x** (latest 3.x line). Structured JSON logs via Boot's built-in `logging.structured.format`.
5. **GitHub only** (github.com). GitHub Enterprise hosts out of scope unless asked.
6. **Token handling**: the user token is held in memory for the duration of an analysis; if it must be
   persisted (webhook re-analysis of private repos, Phase 7) it is encrypted with AES-GCM using a key
   from `ARCHLENS_TOKEN_ENCRYPTION_KEY`. Never logged (custom `toString` masking + log filter).
7. **Async execution** of analyses on a bounded virtual-thread executor in-process (no external queue)
   for v1; the port allows swapping for SQS later.
8. **LLM provider is pluggable** (`ARCHLENS_LLM_PROVIDER`). Default `claude-cli` uses the locally installed Claude
   Code CLI and its login (backend must run on the host for this). `ARCHLENS_LLM_MODEL` blank = provider default
   (Anthropic API adapter: `claude-opus-5-5`). The Anthropic SDK is confined to its adapter.
9. **Rate limiting** per IP with an in-process token bucket (Bucket4j) backed by Redis in Phase 6.
10. **Frontend** served by nginx in Docker; dev uses Vite proxy to `localhost:8080`. Tailwind v4.
11. **Testcontainers** tests run whenever Docker is available (`@Testcontainers(disabledWithoutDocker = true)`) —
    always in CI.
12. **Static analysis is syntax-only** (JavaParser without symbol solving), so it works on partial trees
    and never needs to build the target repo. Only Java sources get an import graph in v1.
13. **AWS**: Dockerfiles are ECS/Fargate-ready (non-root, `PORT` env, health checks, JVM container
    flags). No Terraform/CDK for our own infra in scope.
