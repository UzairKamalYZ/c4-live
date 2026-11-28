package io.archlens.adapter.out.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.application.port.out.LlmPort;

import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Local models via Ollama's {@code /api/chat}. Passes the JSON schema as {@code format} so
 * Ollama constrains decoding to it, and sets {@code num_ctx} (Ollama's default context is far
 * too small for a fact sheet plus excerpts).
 */
public class OllamaLlm implements LlmPort {

    private final HttpJson http;
    private final ObjectMapper json;
    private final String baseUrl;
    private final String model;
    private final int contextTokens;

    public OllamaLlm(HttpClient client, ObjectMapper json, String baseUrl, String model, int contextTokens, Duration timeout) {
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("ARCHLENS_LLM_MODEL is required for the ollama provider (e.g. qwen2.5-coder:14b)");
        }
        this.http = new HttpJson(client, json, "ollama", timeout);
        this.json = json;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.model = model;
        this.contextTokens = contextTokens;
    }

    @Override
    public String provider() {
        return "ollama";
    }

    @Override
    public LlmCompletion complete(LlmRequest request) {
        var body = new LinkedHashMap<String, Object>();
        body.put("model", model);
        body.put("stream", false);
        body.put("messages", List.of(
                Map.of("role", "system", "content", request.system()),
                Map.of("role", "user", "content", request.prompt())));
        body.put("format", request.responseSchema() == null ? "json" : schemaNode(request.responseSchema()));
        body.put("options", Map.of("num_predict", request.maxOutputTokens(), "num_ctx", contextTokens, "temperature", 0));
        JsonNode response = http.post(baseUrl + "/api/chat", body, Map.of());
        return new LlmCompletion(
                response.path("message").path("content").asText(""),
                response.path("model").asText(model),
                response.path("prompt_eval_count").asInt(-1),
                response.path("eval_count").asInt(-1));
    }

    private Object schemaNode(String schema) {
        try {
            return json.readTree(schema);
        } catch (IOException e) {
            return "json";
        }
    }
}
