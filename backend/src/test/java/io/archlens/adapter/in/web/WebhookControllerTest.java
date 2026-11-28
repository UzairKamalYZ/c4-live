package io.archlens.adapter.in.web;

import io.archlens.application.port.in.GitHubWebhookUseCase;
import io.archlens.application.port.in.RateLimitUseCase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(WebhookController.class)
class WebhookControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    GitHubWebhookUseCase webhooks;

    @MockitoBean
    RateLimitUseCase rateLimits;

    @Test
    void disabledWithoutSecretIs503AndNeverParsesPayload() throws Exception {
        when(webhooks.enabled()).thenReturn(false);

        mvc.perform(post("/api/webhooks/github").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header("X-GitHub-Event", "push"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Webhooks are disabled: set ARCHLENS_WEBHOOK_SECRET"));
        verify(webhooks, never()).onPush(any());
    }

    @Test
    void unsupportedEventsAreAcknowledgedButIgnored() throws Exception {
        when(webhooks.enabled()).thenReturn(true);
        when(webhooks.signatureValid(any(), any())).thenReturn(true);

        mvc.perform(post("/api/webhooks/github").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .header("X-GitHub-Event", "issues").header("X-Hub-Signature-256", "sha256=00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Event 'issues' ignored"));
        verify(webhooks, never()).onPush(any());
    }

    @Test
    void malformedPushPayloadIs400() throws Exception {
        when(webhooks.enabled()).thenReturn(true);
        when(webhooks.signatureValid(any(), any())).thenReturn(true);

        mvc.perform(post("/api/webhooks/github").contentType(MediaType.APPLICATION_JSON).content("{not json")
                        .header("X-GitHub-Event", "push").header("X-Hub-Signature-256", "sha256=00"))
                .andExpect(status().isBadRequest());
    }
}
