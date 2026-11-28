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

## How it works

The code is analysed deterministically. The AI only models the architecture from that evidence, and its output
is validated, compiled into diagrams and drift reports, and stored per commit.

```mermaid
flowchart LR
    R([1 · Request<br/>UI or webhook]) --> I[2 · Ingest<br/>GitHub head + files]
    I --> A[3 · Analyze<br/>facts with evidence]
    A --> L[[4 · LLM<br/>typed C4 JSON]]
    L --> V[5 · Validate<br/>checks + drift]
    V --> C[6 · Compile<br/>Mermaid, DSL, PUML]
    C --> S[(7 · Store & view<br/>snapshot per commit)]
    I -. same commit seen before:<br/>reuse, no download, no AI .-> S
    V -. invalid: repair, max 2× .-> L
    classDef ai fill:#615fff,stroke:#615fff,color:#fff
    class L ai
```

| # | Phase | What happens | Output |
|---|-------|--------------|--------|
| 1 | **Request** | Paste a repo URL in the UI (`POST /api/analyses`, rate-limited per IP in Redis), or a signed GitHub push webhook fires. Progress streams live over SSE. | An `Analysis`, QUEUED → RUNNING |
| 2 | **Ingest** (no AI) | Resolve the head commit SHA of the default branch. **Cache hit:** load the stored snapshot and skip to 7. Otherwise download the tree and only the relevant files. | Source snapshot |
| 3 | **Analyze** (no AI) | Extractors (Maven, Gradle, npm, Go, Java, Spring, Docker, Kubernetes, OpenAPI, Terraform) find modules, frameworks, databases, endpoints and the import graph. Every fact must cite a file that exists. | FactSheet with evidence |
| 4 | **LLM** (the only AI step) | Prompt = FactSheet + redacted code excerpts; the previous model keeps IDs stable. Provider behind `LlmPort`: Claude CLI, Ollama, OpenAI-compatible, Anthropic API. Returns typed JSON only, never diagrams. | C4 draft (JSON) |
| 5 | **Validate** | JSON Schema + semantic checks (parents, links, evidence paths); errors go back to the LLM, at most 2 repairs. The drift engine checks domain independence, cycles, shared databases and `archlens.yml` rules. | C4 graph + drift violations |
| 6 | **Compile** (no AI) | Mermaid C4, Structurizr DSL, C4-PlantUML and a Markdown report; elements link to github.com, pinned to the commit. | Diagrams for L1 / L2 / L3 |
| 7 | **Store & view** | Model, drift and outputs saved per (repo, commit) in Postgres. The UI shows the diagrams, drift table and exports; History diffs any two commits. | Per-commit history |

### Code structure (hexagonal + DDD)

```
domain        pure Java: C4 model, drift rules, diff, prompt building, fact sheet (no frameworks)
application   use cases + ports (interfaces), e.g. LlmPort, SourceRepositoryPort
adapter       in: REST, SSE, webhook · out: GitHub, LLM providers, Postgres, Redis, analysers, compilers
config        composition root: wires adapters to ports
```

Dependencies point inward only. ArchUnit tests fail the build if a layer rule is broken.

### Design principles

- **Evidence first:** every fact, node and edge cites a real file path.
- **AI does one job:** the LLM returns typed C4 JSON; diagrams and drift are deterministic code.
- **Trust, then verify:** schema + semantic validation on every LLM answer, with at most 2 repairs.
- **Pay once per commit:** the same (repo, commit) reuses the stored model: no download, no LLM call.
- **Swappable LLM:** one port, many providers ([`docs/llm-providers.md`](docs/llm-providers.md)).
- **Safe by default:** secrets redacted before prompts, tokens AES-256-GCM encrypted, per-IP rate limit, HMAC-signed
  webhooks, only github.com links in output.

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
