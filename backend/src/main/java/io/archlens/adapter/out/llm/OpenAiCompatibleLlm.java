package io.archlens.adapter.out.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.application.port.out.LlmPort;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Any server speaking the OpenAI Chat Completions protocol: OpenAI itself, Azure-style
 * gateways, OpenRouter, vLLM, LM Studio, LiteLLM, Ollama's /v1, … Asks for a JSON object
 * response; the schema is enforced by our validator rather than the server.
 */
public class OpenAiCompatibleLlm implements LlmPort {

    private final HttpJson http;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final String maxTokensField;

    /**
     * @param maxTokensField "max_tokens" (most compatible servers) or "max_completion_tokens" (newer OpenAI models)
     */
    public OpenAiCompatibleLlm(HttpClient client, ObjectMapper json, String baseUrl, String apiKey, String model,
                               String maxTokensField, Duration timeout) {
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("ARCHLENS_LLM_MODEL is required for the openai provider");
        }
        this.http = new HttpJson(client, json, "openai", timeout);
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model;
        this.maxTokensField = maxTokensField == null || maxTokensField.isBlank() ? "max_tokens" : maxTokensField;
    }

    @Override
    public String provider() {
        return "openai";
    }

    @Override
    public LlmCompletion complete(LlmRequest request) {
        var body = new LinkedHashMap<String, Object>();
        body.put("model", model);
        body.put("messages", List.of(
                Map.of("role", "system", "content", request.system()),
                Map.of("role", "user", "content", request.prompt())));
        body.put(maxTokensField, request.maxOutputTokens());
        body.put("response_format", Map.of("type", "json_object"));
        Map<String, String> headers = apiKey.isBlank() ? Map.of() : Map.of("Authorization", "Bearer " + apiKey);
        JsonNode response = http.post(baseUrl + "/chat/completions", body, headers);
        JsonNode usage = response.path("usage");
        return new LlmCompletion(
                response.path("choices").path(0).path("message").path("content").asText(""),
                response.path("model").asText(model),
                usage.path("prompt_tokens").asInt(-1),
                usage.path("completion_tokens").asInt(-1));
    }
}
