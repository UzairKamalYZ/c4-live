package io.archlens.adapter.out.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.archlens.application.port.out.LlmPort.LlmException;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/** Small JSON-over-HTTP helper shared by HTTP providers. Never echoes request headers in errors. */
final class HttpJson {

    private final HttpClient http;
    private final ObjectMapper json;
    private final String provider;
    private final Duration timeout;

    HttpJson(HttpClient http, ObjectMapper json, String provider, Duration timeout) {
        this.http = http;
        this.json = json;
        this.provider = provider;
        this.timeout = timeout;
    }

    JsonNode post(String url, Object body, Map<String, String> headers) {
        try {
            var builder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
            headers.forEach(builder::header);
            var response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status / 100 != 2) {
                boolean retryable = status == 408 || status == 429 || status >= 500;
                String hint = status == 401 || status == 403 ? " (check the API key)" : "";
                throw new LlmException(provider + " returned HTTP " + status + hint + ": " + snippet(response.body()), retryable);
            }
            return json.readTree(response.body());
        } catch (java.net.http.HttpTimeoutException e) {
            throw new LlmException(provider + " did not answer within " + timeout.toSeconds() + "s", true, e);
        } catch (IOException e) {
            throw new LlmException(provider + " is unreachable at " + URI.create(url).getHost() + ": "
                    + e.getClass().getSimpleName(), true, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("Interrupted while calling " + provider, false, e);
        }
    }

    private static String snippet(String body) {
        String b = body == null ? "" : body.strip();
        return b.length() <= 300 ? b : b.substring(0, 300) + "…";
    }
}
