package io.archlens.adapter.in.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.application.port.in.GitHubWebhookUseCase;
import io.archlens.application.port.in.GitHubWebhookUseCase.PushEvent;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Map;

/**
 * POST /api/webhooks/github — configure on the repository with content type application/json,
 * the shared secret ARCHLENS_WEBHOOK_SECRET and the "push" event.
 */
@RestController
@RequestMapping("/api/webhooks")
class WebhookController {

    private final GitHubWebhookUseCase webhooks;
    private final ObjectMapper json;

    WebhookController(GitHubWebhookUseCase webhooks, ObjectMapper json) {
        this.webhooks = webhooks;
        this.json = json;
    }

    @PostMapping("/github")
    ResponseEntity<Map<String, Object>> github(@RequestBody(required = false) byte[] body,
                                               @RequestHeader(value = "X-GitHub-Event", required = false) String event,
                                               @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature) {
        if (!webhooks.enabled()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("message", "Webhooks are disabled: set ARCHLENS_WEBHOOK_SECRET"));
        }
        if (!webhooks.signatureValid(body, signature)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "Invalid signature"));
        }
        if ("ping".equals(event)) return ResponseEntity.ok(Map.of("message", "pong"));
        if (!"push".equals(event)) return ResponseEntity.ok(Map.of("message", "Event '" + event + "' ignored"));

        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (IOException e) {
            return ResponseEntity.badRequest().body(Map.of("message", "Payload is not JSON"));
        }
        JsonNode repo = root.path("repository");
        var push = new PushEvent(
                repo.path("owner").path("login").asText(repo.path("owner").path("name").asText(null)),
                repo.path("name").asText(null),
                root.path("ref").asText(null),
                repo.path("default_branch").asText(null),
                root.path("after").asText(null),
                root.path("deleted").asBoolean(false));
        var outcome = webhooks.onPush(push);
        var response = new java.util.LinkedHashMap<String, Object>();
        response.put("message", outcome.message());
        if (outcome.analysisId() != null) response.put("analysisId", outcome.analysisId());
        return ResponseEntity.status(outcome.accepted() ? HttpStatus.ACCEPTED : HttpStatus.OK).body(response);
    }
}
