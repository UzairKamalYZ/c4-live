# Offline demo (no GitHub, no LLM costs)

Runs the full stack against the sample repository with a fake GitHub API and a fake LLM CLI.
It's handy for UI work, and it's how the Phase 5 end-to-end check was done.

```bash
docker compose up -d postgres redis
python3 scripts/fake_github.py backend/src/test/resources/sample-repos/shop 18090 &

cd backend && ./mvnw -q package -DskipTests
ARCHLENS_GITHUB_API_URL=http://127.0.0.1:18090 \
ARCHLENS_LLM_PROVIDER=command ARCHLENS_LLM_COMMAND_NAME=fake-llm \
ARCHLENS_LLM_COMMAND="$PWD/../scripts/fake-llm.sh" \
java -jar target/archlens.jar &

cd ../frontend && npm run dev      # http://localhost:5173 → analyse https://github.com/acme/shop
```

The fake GitHub serves only `acme/shop`; an optional third argument sets the commit SHA, so restarting it on a
modified copy of the repo with a new SHA simulates a new commit (that is how the history/diff screenshots were made). Swap `ARCHLENS_LLM_PROVIDER` back to `claude-cli` to use a real model
against the same fake repository.
