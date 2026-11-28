# LLM providers

ArchLens talks to LLMs only through `LlmPort` (`backend/src/main/java/io/archlens/application/port/out/LlmPort.java`).
The provider is chosen at startup with `ARCHLENS_LLM_PROVIDER`; nothing else in the code changes.

Whatever the provider, the core does the same thing: builds one system and one user prompt, estimates tokens
against the budget, and validates the answer (JSON Schema, then semantic rules). If validation fails, it repairs
with focused error feedback, at most `ARCHLENS_LLM_MAX_REPAIR_ATTEMPTS` (default 2) times.

| Provider | `ARCHLENS_LLM_PROVIDER` | Needs | Notes |
|---|---|---|---|
| Claude Code CLI | `claude-cli` (default) | `claude` on PATH, logged in | Uses your existing CLI login. Tools, MCP servers and slash commands disabled. |
| Any other CLI | `command` | the CLI on PATH | Kiro, Gemini, aider, … via a command template. |
| Ollama | `ollama` | Ollama running, `ARCHLENS_LLM_MODEL` | Schema passed as `format` (constrained decoding). |
| OpenAI-compatible | `openai` | `OPENAI_API_KEY`, `ARCHLENS_LLM_MODEL` | OpenAI, OpenRouter, vLLM, LM Studio, LiteLLM, Ollama `/v1`. |
| Anthropic API | `anthropic` | `ANTHROPIC_API_KEY` | Official Java SDK; default model `claude-opus-5-5`, effort `high`, refusal fallbacks on. |

## Claude Code CLI (default)

```bash
docker compose up -d postgres redis
cd backend && ARCHLENS_LLM_PROVIDER=claude-cli ./mvnw spring-boot:run
```

The backend must run **on the host**, because a container has no `claude`. ArchLens runs:

```
claude -p --output-format json --tools "" --strict-mcp-config --disable-slash-commands \
       --no-session-persistence --system-prompt "<system>" [--model <ARCHLENS_LLM_MODEL>] < prompt
```

- The user prompt goes in on stdin, so there's no argument-length limit.
- The process runs in an empty temp directory, so no project `CLAUDE.md` or local files get picked up.
- Token usage is read from the JSON envelope.

Extra flags go in `ARCHLENS_CLAUDE_CLI_EXTRA_ARGS` (comma-separated), e.g. `--max-budget-usd,1`.

## Any other CLI (`command`)

`ARCHLENS_LLM_COMMAND` is the argv, comma-separated. These placeholders are supported:

| Placeholder | Replaced with |
|---|---|
| `{prompt}` | user prompt as an argument |
| `{prompt_file}` | path to a temp file with the prompt |
| `{system}` | system prompt (if absent, it is prepended to the prompt) |
| `{model}` | `ARCHLENS_LLM_MODEL` (dropped with its flag when blank) |
| `{max_tokens}` | output budget |

If neither `{prompt}` nor `{prompt_file}` is present, the prompt goes to stdin. `ARCHLENS_LLM_COMMAND_OUTPUT` is
`TEXT` (stdout is the answer) or `CLAUDE_JSON`.

Example shape (check your CLI's own flags; these are illustrative):

```bash
ARCHLENS_LLM_PROVIDER=command
ARCHLENS_LLM_COMMAND_NAME=kiro
ARCHLENS_LLM_COMMAND=kiro-cli,chat,--no-interactive,{prompt_file}
```

**Security:** the prompt contains content from the analysed repository, which is untrusted. Configure the CLI so
it cannot run tools or shell commands, and doesn't auto-approve actions.

## Ollama

```bash
ARCHLENS_LLM_PROVIDER=ollama
ARCHLENS_LLM_MODEL=qwen2.5-coder:14b
ARCHLENS_OLLAMA_URL=http://localhost:11434            # from Docker: http://host.docker.internal:11434
ARCHLENS_OLLAMA_CONTEXT_TOKENS=65536                  # Ollama's default context is too small
```

## OpenAI-compatible

```bash
ARCHLENS_LLM_PROVIDER=openai
ARCHLENS_OPENAI_BASE_URL=https://api.openai.com/v1
OPENAI_API_KEY=...
ARCHLENS_LLM_MODEL=<model id>
ARCHLENS_OPENAI_MAX_TOKENS_FIELD=max_completion_tokens   # newer OpenAI models; most compatible servers use max_tokens
```

## Anthropic API

```bash
ARCHLENS_LLM_PROVIDER=anthropic
ANTHROPIC_API_KEY=...
# optional
ARCHLENS_LLM_MODEL=claude-opus-5-5
ARCHLENS_ANTHROPIC_EFFORT=high      # low | medium | high | xhigh | max
ARCHLENS_ANTHROPIC_FALLBACKS=default
```

## Adding a provider

1. Implement `LlmPort` in `adapter/out/llm/` (HTTP providers can reuse `HttpJson`).
2. Add a settings record to `LlmSettings`, then a `case` to `LlmProviderFactory`.
3. Bind its properties in `config/LlmConfig` and `application.yml`, and document them in `.env.example`.
4. Test against `FakeHttpServer` or a fake script, never the real service.

## Budgets

| Variable | Default | Meaning |
|---|---|---|
| `ARCHLENS_LLM_MAX_INPUT_TOKENS` | 60000 | estimated prompt size per call; excerpts are dropped to fit, and the call is refused if facts alone don't fit |
| `ARCHLENS_LLM_MAX_OUTPUT_TOKENS` | 16000 | output cap passed to the provider |
| `ARCHLENS_LLM_MAX_TOTAL_TOKENS` | 250000 | cap across the first attempt and repairs, checked before each call |
| `ARCHLENS_LLM_EXCERPT_TOKEN_BUDGET` | 20000 | share of input for source excerpts (redacted, max 120 lines each) |
| `ARCHLENS_LLM_MAX_REPAIR_ATTEMPTS` | 2 | retries after failed validation |

Metrics: `archlens.llm.requests` (timer, tags provider/outcome) and `archlens.llm.tokens` (counter, tags provider/direction).
