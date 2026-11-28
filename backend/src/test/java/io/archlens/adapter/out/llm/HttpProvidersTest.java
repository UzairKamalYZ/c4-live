package io.archlens.adapter.out.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.application.port.out.LlmPort.LlmException;
import io.archlens.application.port.out.LlmPort.LlmRequest;
import io.archlens.testsupport.FakeHttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.http.HttpClient;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Ollama, OpenAI-compatible and Anthropic adapters against a local stub server. */
class HttpProvidersTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final LlmRequest REQUEST = new LlmRequest("sys", "user", "{\"type\":\"object\"}", 4000);
    private final FakeHttpServer server = new FakeHttpServer();

    @AfterEach
    void stop() {
        server.close();
    }

    private JsonNode lastBody() throws Exception {
        return JSON.readTree(server.requests().getLast().body());
    }

    @Test
    void ollamaSendsSchemaAsFormatAndContextSize() throws Exception {
        server.respond(200, "{\"model\":\"qwen2.5-coder:14b\",\"message\":{\"role\":\"assistant\",\"content\":\"{}\"},\"prompt_eval_count\":120,\"eval_count\":30}");
        var llm = new OllamaLlm(HttpClient.newHttpClient(), JSON, server.url() + "/", "qwen2.5-coder:14b", 65536, Duration.ofSeconds(5));

        var completion = llm.complete(REQUEST);

        assertThat(completion.text()).isEqualTo("{}");
        assertThat(completion.inputTokens()).isEqualTo(120);
        assertThat(completion.outputTokens()).isEqualTo(30);
        assertThat(server.requests().getLast().path()).isEqualTo("/api/chat");
        var body = lastBody();
        assertThat(body.path("format").path("type").asText()).isEqualTo("object");
        assertThat(body.path("options").path("num_ctx").asInt()).isEqualTo(65536);
        assertThat(body.path("options").path("num_predict").asInt()).isEqualTo(4000);
        assertThat(body.path("stream").asBoolean()).isFalse();
        assertThat(body.path("messages").get(0).path("role").asText()).isEqualTo("system");
    }

    @Test
    void ollamaRequiresModel() {
        assertThatThrownBy(() -> new OllamaLlm(HttpClient.newHttpClient(), JSON, server.url(), "", 1, Duration.ofSeconds(1)))
                .hasMessageContaining("ARCHLENS_LLM_MODEL");
    }

    @Test
    void openAiCompatibleRequestAndUsage() throws Exception {
        server.respond(200, "{\"model\":\"m-1\",\"choices\":[{\"message\":{\"content\":\"{\\\"nodes\\\":[]}\"}}],\"usage\":{\"prompt_tokens\":11,\"completion_tokens\":7}}");
        var llm = new OpenAiCompatibleLlm(HttpClient.newHttpClient(), JSON, server.url() + "/v1", "sk-test-key", "m-1",
                "max_completion_tokens", Duration.ofSeconds(5));

        var completion = llm.complete(REQUEST);

        assertThat(completion.text()).isEqualTo("{\"nodes\":[]}");
        assertThat(completion.inputTokens()).isEqualTo(11);
        var recorded = server.requests().getLast();
        assertThat(recorded.path()).isEqualTo("/v1/chat/completions");
        assertThat(recorded.header("Authorization")).isEqualTo("Bearer sk-test-key");
        var body = lastBody();
        assertThat(body.path("max_completion_tokens").asInt()).isEqualTo(4000);
        assertThat(body.has("max_tokens")).isFalse();
        assertThat(body.path("response_format").path("type").asText()).isEqualTo("json_object");
    }

    @Test
    void httpErrorsAreMappedWithoutLeakingKey() {
        var llm = new OpenAiCompatibleLlm(HttpClient.newHttpClient(), JSON, server.url(), "sk-secret-123", "m", null,
                Duration.ofSeconds(5));

        server.respond(429, "{\"error\":\"slow down\"}");
        assertThatThrownBy(() -> llm.complete(REQUEST))
                .isInstanceOfSatisfying(LlmException.class, e -> assertThat(e.retryable()).isTrue());

        server.respond(401, "{\"error\":\"bad key\"}");
        assertThatThrownBy(() -> llm.complete(REQUEST))
                .isInstanceOfSatisfying(LlmException.class, e -> {
                    assertThat(e.retryable()).isFalse();
                    assertThat(e.getMessage()).contains("check the API key").doesNotContain("sk-secret-123");
                });
    }

    @Test
    void unreachableServerIsRetryable() {
        server.close();
        var llm = new OllamaLlm(HttpClient.newHttpClient(), JSON, server.url(), "m", 1024, Duration.ofSeconds(2));

        assertThatThrownBy(() -> llm.complete(REQUEST))
                .isInstanceOfSatisfying(LlmException.class, e -> assertThat(e.retryable()).isTrue());
    }

    @Test
    void anthropicSdkRequestShapeAndResponse() throws Exception {
        server.respond(200, """
                {"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-5",
                 "content":[{"type":"text","text":"{\\"nodes\\":[]}"}],
                 "stop_reason":"end_turn","stop_sequence":null,
                 "usage":{"input_tokens":50,"output_tokens":20,"cache_read_input_tokens":5,"cache_creation_input_tokens":0}}
                """);
        var llm = new AnthropicApiLlm("test-key", server.url(), "", "high", "default", Duration.ofSeconds(10));

        var completion = llm.complete(REQUEST);

        assertThat(completion.text()).isEqualTo("{\"nodes\":[]}");
        assertThat(completion.inputTokens()).isEqualTo(55);
        assertThat(completion.outputTokens()).isEqualTo(20);
        assertThat(completion.model()).isEqualTo("claude-opus-5-5");
        var recorded = server.requests().getLast();
        assertThat(recorded.path()).isEqualTo("/v1/messages");
        assertThat(recorded.header("anthropic-beta")).isEqualTo(AnthropicApiLlm.FALLBACK_BETA);
        var body = lastBody();
        assertThat(body.path("model").asText()).isEqualTo("claude-opus-5-5");
        assertThat(body.path("max_tokens").asInt()).isEqualTo(4000);
        assertThat(body.path("system").asText()).isEqualTo("sys");
        assertThat(body.path("output_config").path("effort").asText()).isEqualTo("high");
        assertThat(body.path("fallbacks").asText()).isEqualTo("default");
        assertThat(body.has("temperature")).isFalse();
        assertThat(body.has("thinking")).isFalse();
    }

    @Test
    void anthropicRefusalIsNotRetryable() {
        server.respond(200, """
                {"id":"msg_2","type":"message","role":"assistant","model":"claude-opus-5-5","content":[],
                 "stop_reason":"refusal","stop_sequence":null,"usage":{"input_tokens":1,"output_tokens":0}}
                """);
        var llm = new AnthropicApiLlm("k", server.url(), null, null, "", Duration.ofSeconds(10));

        assertThatThrownBy(() -> llm.complete(REQUEST)).hasMessageContaining("refusal");
        assertThat(server.requests().getLast().header("anthropic-beta")).isNull();
    }

    @Test
    void anthropicAuthErrorIsActionable() {
        server.respond(401, "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"invalid x-api-key\"}}");
        var llm = new AnthropicApiLlm("wrong", server.url(), null, "high", "", Duration.ofSeconds(10));

        assertThatThrownBy(() -> llm.complete(REQUEST))
                .isInstanceOfSatisfying(LlmException.class, e -> {
                    assertThat(e.retryable()).isFalse();
                    assertThat(e.getMessage()).contains("401").contains("ANTHROPIC_API_KEY");
                });
    }
}
