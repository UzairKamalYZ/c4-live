# CLAUDE.md — ArchLens

ArchLens turns a GitHub repo URL into a C4 model (L1 Context, L2 Containers, L3 Components),
detects architecture drift and tracks the model per commit. See `docs/PLAN.md` for phases and assumptions.

## Layout

```
backend/    Java 21, Spring Boot 3.5, Maven — hexagonal + DDD
frontend/   React 19 + TypeScript + Vite + Tailwind v4, Mermaid 12 + DOMPurify
docs/       Plan, ADRs
docker-compose.yml   postgres, redis, backend, frontend
.github/workflows/ci.yml   build + test both apps, build images
```

## Backend architecture (enforced by ArchUnit: `HexagonalArchitectureTest`)

```
io.archlens
├── domain/                 Pure Java: aggregates, value objects, domain services. No frameworks.
│   ├── analysis/           Analysis aggregate, lifecycle QUEUED → RUNNING(stages) → COMPLETED|FAILED
│   ├── repo/               RepoCoordinates (github.com only), AccessToken (masked)
│   ├── model/              C4 graph (C4.Node/Edge/Violation, C4Graph, C4Draft), C4GraphValidator, GenerationStats,
│                           C4Views (context/containers/components with lifted edges), SourceLinks, ModelArtifacts
│   ├── prompt/             ExcerptSelector (token-budgeted), SecretRedactor, PromptBuilder, TokenEstimator, LlmBudget
│   ├── drift/              DriftEngine (built-in + archlens.yml rules), DriftConfig, PackagePattern (ArchUnit-style)
│   ├── history/            ModelSnapshot (stored model per repo+commit), SnapshotSummary
│   ├── diff/               GraphDiffer (id, then type+name matching), GraphDiff, DiffGraph (union for the visual diff)
│   ├── source/             SourceSnapshot (tree + fetched files), FileSelector (what to fetch), IngestLimits, HeadCommit
│   └── facts/              FactSheet model, FactCollector (evidence-checked builder), ModuleResolver,
│                           FrameworkCatalog, LanguageDetector
├── application/            Use cases. No frameworks.
│   ├── port/in/            Inbound ports (interfaces) — what controllers call
│   ├── port/out/           Outbound ports (interfaces) — LlmPort, SourceRepositoryPort, AnalysisRepositoryPort…
│   └── service/            Use-case implementations (plain classes)
├── adapter/
│   ├── in/web/             REST + SSE controllers, WebhookController (HMAC-verified), rate-limit interceptor, DTOs.
│   └── out/<tech>/         persistence, github, analysis, llm, compiler, cache — implement outbound ports
│       ├── github/         GitHubSourceRepository (REST: repo → commit → tree → contents)
│       ├── llm/            LlmPort impls: CommandLineLlm (+ClaudeCli preset), OllamaLlm, OpenAiCompatibleLlm,
│       │                   AnthropicApiLlm (official SDK), MeteredLlm, LlmProviderFactory (the only switch)
│       ├── json/           JacksonC4JsonCodec: FactSheet JSON, JSON Schema validation, LLM text → C4Draft
│       ├── compiler/       ModelCompiler impls: Mermaid C4, C4-PlantUML, Structurizr DSL, Markdown report
│       ├── metrics/        MeteredEventPublisher: per-stage timers, outcome counters
│       ├── persistence/    JdbcAnalysisRepository, JdbcSnapshotRepository (Postgres JSONB; own Jackson mapper),
│       │                   JdbcTokenVault + AesGcmTokenCipher (user tokens, AES-256-GCM, repo key as AAD),
│       │                   in-memory variants for unit tests
│       ├── cache/          RedisRateLimiter (fixed window, Lua INCR+PEXPIRE, fails open)
│       └── analysis/       FactExtractor impls: Maven, Gradle, npm, Go, Java (JavaParser), Spring config,
│                           Dockerfile/compose, Kubernetes/Helm, OpenAPI, Terraform/CDK; ArchlensYmlParser
└── config/                 Composition root: the only place that wires adapters to services
```

Rules (each is an ArchUnit test — the build fails if broken):
- `domain` and `application` must not import Spring, Jakarta, Jackson, Hibernate, Micrometer, SLF4J or the Anthropic SDK.
- Dependencies point inward: adapter → application → domain. Adapters never depend on each other.
- Inbound adapters only use `application.port.in`; never services or outbound ports directly.
- Ports are interfaces. Nothing except `config` depends on `config`.
- No package cycles in `domain.*` or `adapter.*.*`.

## Pipeline invariants (do not break)
- Ingest + static analysis are deterministic — no LLM.
- The LLM returns **typed C4 graph JSON only**, citing file paths for every node/edge. It never writes Mermaid/PlantUML.
- Every LLM output goes through schema + semantic validation; repair loop retries at most 2×.
- Compilers (Mermaid, Structurizr, PlantUML, Markdown) and the drift engine are deterministic code.
- Same (repo, commitSha) ⇒ cached model, no LLM call.
- The LLM is behind `LlmPort`; tests use a fake adapter, never the real API.

## Persistence, cache and history
- Analyses and snapshots live in Postgres; migrations in `backend/src/main/resources/db/migration` (Flyway, never edit
  an applied migration — add `V<n>__*.sql`).
- SHA cache: INGEST resolves the default-branch head first (`SourceRepositoryPort.resolveHead`); a stored snapshot for
  that commit skips download, static analysis and the LLM. Stages are still reported in order (as "reused/skipped").
- Stable ids across commits: the latest earlier snapshot is passed to the LLM as `<previous-model>`.
- Diffs ignore descriptions/evidence wording; only name/type/parent/tech changes count as "changed".
- `POST /api/analyses` is rate-limited per client IP via Redis (`ARCHLENS_RATE_LIMIT_PER_MINUTE`, 0 = off).
- Tests that need a `SourceRepositoryPort` use `testsupport.FixtureSource` (counts head lookups and fetches).

## Drift conventions
- Drift rules are deterministic domain code (`domain.drift`); they run at VALIDATE on fresh models only and the
  violations are stored with the snapshot (a cached commit keeps its violations; `force` re-evaluates).
- New built-in rule = a method in `DriftEngine` + id/default severity in `DriftConfig.BUILT_IN` + docs in
  `docs/archlens-yml.md` + a test in `DriftEngineTest`. The sample `shop` repo deliberately has drift (domain→infra,
  domain→Spring/JPA, a package cycle, a shared database) — tests rely on it.
- Bad `archlens.yml` content never fails an analysis: it becomes a low `archlens-config` finding.
- This repo has its own `archlens.yml` (dogfooding the hexagonal rules).

## Webhooks and tokens
- `POST /api/webhooks/github`: HMAC-SHA256 (`X-Hub-Signature-256`) verified in constant time; 503 without
  `ARCHLENS_WEBHOOK_SECRET`; only pushes to the default branch start an analysis (the SHA cache dedupes redeliveries).
- User tokens are stored only if `ARCHLENS_TOKEN_ENCRYPTION_KEY` is set, encrypted with AES-256-GCM, for webhook
  re-analysis of private repos. Never log or return them.

## LLM conventions
- Provider chosen by `ARCHLENS_LLM_PROVIDER` (claude-cli default | command | ollama | openai | anthropic); see `docs/llm-providers.md`.
- New provider = `LlmPort` impl in `adapter.out.llm` + case in `LlmProviderFactory` + settings. No core changes.
- Prompts are provider-neutral (one system + one user message, stateless repair) so CLIs work.
- Never send unredacted source: excerpts go through `SecretRedactor`; repo text is fenced as data in the prompt.
- CLI providers must not be able to run tools (`--tools ""` for claude); they run in an empty temp dir.
- Schemas live in `backend/src/main/resources/schema/` (`c4-draft` = LLM output, `c4-graph` = public API).
- Tests never call a real LLM: use `FakeLlm` (scripted), `FakeHttpServer`, or a fake CLI script.

## Compiler conventions
- Compilers are pure functions of (graph, views, links); output is deterministic and covered by golden files in
  `backend/src/test/resources/golden/` (regenerate: `./mvnw test -Dtest=CompilerGoldenTest -Darchlens.updateGolden=true`,
  then review the diff).
- Golden output is checked by the real parsers: Structurizr DSL + PlantUML (`CompilerSyntaxTest`), mermaid.js
  (`frontend/src/diagram/goldens.test.ts`).
- All LLM-authored text goes through `Labels` (no quotes/newlines/`%`/`!`/`$`, `name(` broken up for PlantUML macros).
- Links only via `SourceLinks` (github.com permalink pinned to the commit).

## Static analysis conventions
- A new analyzer = a `FactExtractor` in `adapter.out.analysis`, registered in `DefaultExtractors`.
- Extractors write only through `FactCollector`; it rejects facts whose evidence paths are not in the tree.
- Never throw for a bad file: `collector.warn(...)` and continue (the service also isolates crashes).
- Never put secrets in facts: skip secret-looking keys, strip URL user-info (`ConnectionStrings`).
- Parse untrusted input safely: `Yamls.newYaml()` (SafeConstructor + limits), XXE-safe XML (`MavenExtractor.parseXml`).
- Output must be deterministic (sorted); `SampleRepoFactSheetTest.deterministic` guards this.
- Fixture repos live in `backend/src/test/resources/sample-repos/`; `FakeGitHubServer` serves them over HTTP.

## Security conventions
- User GitHub tokens: wrap in `AccessToken` immediately; never log, never put in exceptions; persist only AES-GCM encrypted.
- Only `github.com` links in generated output; sanitize Mermaid SVG with DOMPurify in the UI.
- Config only via env vars (see `.env.example`); never commit `.env`.

## Commands

Backend (from `backend/`):
```
./mvnw verify                 # unit + ArchUnit (surefire) + *IT Testcontainers tests (failsafe; skipped without Docker)
./mvnw test                   # unit + ArchUnit only
./mvnw spring-boot:run        # needs postgres + redis: docker compose up -d postgres redis
```

Frontend (from `frontend/`):
```
npm ci
npm run dev                   # http://localhost:5173, proxies /api to :8080
npm test                      # vitest
npm run build                 # tsc + vite build
```

Everything:
```
cp .env.example .env
docker compose up --build     # UI http://localhost:3000, API http://localhost:8080
```

## Conventions
- Tests for every domain/application service; controllers contain no business logic.
- Unit tests: `*Test.java` (surefire). Integration tests needing Docker: `*IT.java` (failsafe),
  annotated `@Testcontainers(disabledWithoutDocker = true)`.
- Value objects as records; validate in compact constructors; throw `DomainException` (→ HTTP 400 problem detail).
- Inject `java.time.Clock` instead of calling `Instant.now()` in services.
- New outbound integration = new port interface in `application.port.out` + adapter in `adapter.out.<tech>` + wiring in `config`
  + add the adapter to the onion rule in `HexagonalArchitectureTest`.
- Logs are structured JSON (`logging.structured.format.console`, default `ecs`).
- Frontend: strict TS, API calls only through `src/api/client.ts`; SSE only through `src/api/events.ts`.
- Mermaid SVG is always passed through `sanitizeSvg` (DOMPurify; only github.com links survive). Mermaid's C4
  renderer ignores `$link`, so element→GitHub links are wired by `wireLinks` from `githubFileUrl` permalinks.
- Progress UI state is a pure reducer over SSE events (`analysis/progress.ts`); the server replays history on
  every (re)connect, so the reducer resets on the first event of a connection.
- Offline full-stack demo / manual E2E: `docs/offline-demo.md`.
