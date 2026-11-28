package io.archlens;

import io.archlens.application.port.out.LlmPort;
import io.archlens.testsupport.FakeGitHubServer;
import io.archlens.testsupport.FakeLlm;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Boots the full app against real Postgres + Redis containers, a fake GitHub API serving the
 * "shop" fixture, and a scripted LLM — then runs an analysis end to end over HTTP.
 */
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureObservability(tracing = false)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@org.junit.jupiter.api.TestMethodOrder(org.junit.jupiter.api.MethodOrderer.OrderAnnotation.class)
class ApplicationIT {

    static final int RATE_LIMIT = 4;
    static final String WEBHOOK_SECRET = "it-webhook-secret";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static final FakeGitHubServer GITHUB = startGitHub();

    private static FakeGitHubServer startGitHub() {
        try {
            return new FakeGitHubServer("acme", "shop", "shop");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void github(DynamicPropertyRegistry registry) {
        registry.add("archlens.github.api-url", () -> GITHUB.baseUri().toString());
        registry.add("archlens.security.rate-limit-per-minute", () -> String.valueOf(RATE_LIMIT));
        registry.add("archlens.security.webhook-secret", () -> WEBHOOK_SECRET);
        registry.add("archlens.security.token-encryption-key", () -> java.util.Base64.getEncoder().encodeToString(new byte[32]));
    }

    @AfterAll
    static void stopGitHub() {
        GITHUB.close();
    }

    @TestConfiguration
    static class FakeLlmConfig {
        @Bean
        @Primary
        LlmPort fakeLlm() {
            return new FakeLlm().thenAnswer(FakeLlm.shopDraft());
        }
    }

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    LlmPort llm;

    @SuppressWarnings("unchecked")
    private Map<String, Object> runAnalysis() throws InterruptedException {
        var created = http.postForObject("/api/analyses", Map.of("repoUrl", "https://github.com/acme/shop"), Map.class);
        var id = (String) created.get("analysisId");
        Map<String, Object> analysis = Map.of();
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (Instant.now().isBefore(deadline)) {
            analysis = http.getForObject("/api/analyses/" + id, Map.class);
            if ("COMPLETED".equals(analysis.get("status")) || "FAILED".equals(analysis.get("status"))) break;
            Thread.sleep(100);
        }
        return analysis;
    }

    @Test
    void flywayMigratesSchema() {
        var tables = jdbc.queryForList(
                "select table_name from information_schema.tables where table_schema = 'public'", String.class);

        assertThat(tables).contains("repository", "analysis", "snapshot");
    }

    @Test
    void healthIsUp() {
        var health = http.getForObject("/actuator/health", Map.class);

        assertThat(health).containsEntry("status", "UP");
    }

    @Test
    @org.junit.jupiter.api.Order(1)
    @SuppressWarnings("unchecked")
    void analysisRunsEndToEnd() throws InterruptedException {
        var created = http.postForObject("/api/analyses", Map.of("repoUrl", "https://github.com/acme/shop"), Map.class);
        var id = (String) created.get("analysisId");

        Map<String, Object> analysis = Map.of();
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (Instant.now().isBefore(deadline)) {
            analysis = http.getForObject("/api/analyses/" + id, Map.class);
            if ("COMPLETED".equals(analysis.get("status")) || "FAILED".equals(analysis.get("status"))) break;
            Thread.sleep(100);
        }

        assertThat(analysis).containsEntry("status", "COMPLETED").containsEntry("repo", "acme/shop");
        var graph = (Map<String, Object>) analysis.get("graph");
        assertThat(graph).containsEntry("commitSha", "0123456789abcdef0123456789abcdef01234567");
        var nodes = (List<Map<String, Object>>) graph.get("nodes");
        assertThat(nodes).hasSize(18).anySatisfy(n -> assertThat(n).containsEntry("type", "external-system"));
        assertThat((Map<String, Object>) analysis.get("generation")).containsEntry("attempts", 1).containsEntry("provider", "fake");
        var views = (List<Map<String, Object>>) analysis.get("views");
        assertThat(views).extracting(v -> v.get("key")).startsWith("context", "containers:acme-shop");
        var violations = (List<Map<String, Object>>) graph.get("violations");
        assertThat(violations).extracting(v -> v.get("ruleId")).contains("no-shared-database", "domain-independence");
        assertThat(violations).allSatisfy(v -> assertThat(v.get("severity")).isIn("high", "medium", "low"));
        assertThat((String) views.getFirst().get("mermaid")).startsWith("C4Context");

        var report = http.getForEntity("/api/analyses/" + id + "/export?format=md", String.class);
        assertThat(report.getStatusCode().value()).isEqualTo(200);
        assertThat(report.getBody()).startsWith("# Architecture of acme/shop");
        assertThat(report.getHeaders().getFirst("Content-Disposition")).contains(".md");
        var dsl = http.getForObject("/api/analyses/" + id + "/export?format=structurizr", String.class);
        assertThat(dsl).startsWith("workspace");
        var bad = http.getForEntity("/api/analyses/" + id + "/export?format=svg", String.class);
        assertThat(bad.getStatusCode().value()).isEqualTo(400);

        // SSE: after completion the stream replays the full history and closes
        var sse = http.exchange(org.springframework.http.RequestEntity.get("/api/analyses/" + id + "/events")
                .accept(org.springframework.http.MediaType.TEXT_EVENT_STREAM).build(), String.class);
        assertThat(sse.getHeaders().getContentType().toString()).startsWith("text/event-stream");
        assertThat(sse.getBody())
                .contains("event:stage-started", "event:stage-completed", "event:progress", "\"stage\":\"LLM\"")
                .contains("event:completed")
                .contains("\"durationMs\":");
        assertThat(http.getForEntity("/api/analyses/" + java.util.UUID.randomUUID() + "/events", String.class)
                .getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void prometheusEndpointIsExposed() {
        assertThat(http.getForObject("/actuator/prometheus", String.class)).contains("application=\"archlens\"");
    }

    @Test
    @org.junit.jupiter.api.Order(2)
    @SuppressWarnings("unchecked")
    void sameCommitIsServedFromCacheAndHistoryAndDiffWork() throws InterruptedException {
        int llmCallsBefore = ((FakeLlm) llm).requests().size();

        var second = runAnalysis();

        assertThat(second).containsEntry("status", "COMPLETED").containsEntry("fromCache", true);
        assertThat(((FakeLlm) llm).requests()).hasSize(llmCallsBefore); // no new LLM call
        assertThat((List<?>) ((Map<String, Object>) second.get("graph")).get("nodes")).hasSize(18);
        assertThat(http.getForObject("/api/analyses/" + second.get("id") + "/export?format=md", String.class))
                .startsWith("# Architecture of acme/shop");

        // durable: the row in Postgres says the same (survives a restart; nothing is kept only in memory)
        assertThat(jdbc.queryForObject("select from_cache from analysis where id = ?::uuid", Boolean.class, second.get("id"))).isTrue();

        var history = http.getForObject("/api/repos/acme/shop/history", List.class);
        assertThat(history).hasSize(1);
        var entry = (Map<String, Object>) history.getFirst();
        assertThat(entry).containsEntry("commitSha", "0123456789abcdef0123456789abcdef01234567")
                .containsEntry("elements", 18).containsEntry("provider", "fake");

        var diff = http.getForObject("/api/repos/acme/shop/diff?from=0123456&to=0123456789abcdef", Map.class);
        assertThat((Map<String, Object>) ((Map<String, Object>) diff.get("diff")).get("summary")).containsEntry("addedNodes", 0);
        assertThat((List<?>) diff.get("views")).isNotEmpty();
        assertThat(http.getForEntity("/api/repos/acme/shop/diff?from=0123456&to=fffffff", String.class)
                .getStatusCode().value()).isEqualTo(404);
        assertThat(http.getForEntity("/api/repos/acme/shop/diff?from=main&to=0123456", String.class)
                .getStatusCode().value()).isEqualTo(400);
        assertThat(http.getForObject("/api/repos/acme/never-analysed/history", List.class)).isEmpty();
    }

    @Test
    @org.junit.jupiter.api.Order(3)
    void startingTooManyAnalysesIsRateLimited() throws Exception {
        // JDK client on purpose: TestRestTemplate's Apache client silently retries 429s after Retry-After
        var client = java.net.http.HttpClient.newHttpClient();
        var request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(http.getRootUri() + "/api/analyses"))
                .header("Content-Type", "application/json")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"repoUrl\":\"https://github.com/acme/shop\"}"))
                .build();
        java.net.http.HttpResponse<String> last = null;
        for (int i = 0; i <= RATE_LIMIT; i++) {
            last = client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
            if (last.statusCode() == 429) break;
        }
        assertThat(last.statusCode()).isEqualTo(429);
        assertThat(last.headers().firstValue("Retry-After")).hasValueSatisfying(v -> assertThat(Integer.parseInt(v)).isBetween(1, 60));
        assertThat(last.body()).contains("At most " + RATE_LIMIT + " analyses per minute");
        // reads are not limited
        assertThat(http.getForEntity("/api/repos/acme/shop/history", String.class).getStatusCode().value()).isEqualTo(200);
    }

    private java.net.http.HttpResponse<String> webhook(String event, String body, String signature) throws Exception {
        var builder = java.net.http.HttpRequest.newBuilder(java.net.URI.create(http.getRootUri() + "/api/webhooks/github"))
                .header("Content-Type", "application/json").header("X-GitHub-Event", event)
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body));
        if (signature != null) builder.header("X-Hub-Signature-256", signature);
        return java.net.http.HttpClient.newHttpClient().send(builder.build(), java.net.http.HttpResponse.BodyHandlers.ofString());
    }

    private static String sign(String body) throws Exception {
        var mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(WEBHOOK_SECRET.getBytes(), "HmacSHA256"));
        return "sha256=" + java.util.HexFormat.of().formatHex(mac.doFinal(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test
    @org.junit.jupiter.api.Order(4)
    @SuppressWarnings("unchecked")
    void signedPushWebhookTriggersReanalysis() throws Exception {
        String ping = "{\"zen\":\"Keep it logically awesome.\"}";
        assertThat(webhook("ping", ping, sign(ping)).statusCode()).isEqualTo(200);
        assertThat(webhook("ping", ping, null).statusCode()).isEqualTo(401);
        assertThat(webhook("ping", ping, "sha256=" + "0".repeat(64)).statusCode()).isEqualTo(401);

        String otherBranch = """
                {"ref":"refs/heads/feature","after":"0123456789abcdef0123456789abcdef01234567",
                 "repository":{"name":"shop","owner":{"login":"acme"},"default_branch":"main"}}""";
        var ignored = webhook("push", otherBranch, sign(otherBranch));
        assertThat(ignored.statusCode()).isEqualTo(200);
        assertThat(ignored.body()).contains("ignored");

        String push = otherBranch.replace("refs/heads/feature", "refs/heads/main");
        var accepted = webhook("push", push, sign(push));
        assertThat(accepted.statusCode()).isEqualTo(202);
        var id = (String) new com.fasterxml.jackson.databind.ObjectMapper().readValue(accepted.body(), Map.class).get("analysisId");

        Map<String, Object> analysis = Map.of();
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (Instant.now().isBefore(deadline)) {
            analysis = http.getForObject("/api/analyses/" + id, Map.class);
            if ("COMPLETED".equals(analysis.get("status")) || "FAILED".equals(analysis.get("status"))) break;
            Thread.sleep(100);
        }
        assertThat(analysis).containsEntry("status", "COMPLETED").containsEntry("fromCache", true);
        // tampered body with the old signature is rejected
        assertThat(webhook("push", push.replace("shop", "evil"), sign(push)).statusCode()).isEqualTo(401);
    }
}
