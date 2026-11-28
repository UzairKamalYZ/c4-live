#!/bin/sh
# Stand-in LLM CLI for offline demos (ARCHLENS_LLM_PROVIDER=command): reads the prompt on stdin,
# waits a moment so progress is visible, prints the canned model for the sample "shop" repo.
cat > /dev/null
sleep "${FAKE_LLM_DELAY:-4}"
cat "$(dirname "$0")/../backend/src/test/resources/llm-responses/shop-draft.json"
