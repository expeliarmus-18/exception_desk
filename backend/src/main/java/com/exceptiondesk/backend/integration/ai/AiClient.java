package com.exceptiondesk.backend.integration.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
public class AiClient {
    private final ObjectMapper mapper;
    private final String secret;
    private final URI endpoint;
    private final int timeoutSeconds;
    private final HttpClient http;

    public AiClient(ObjectMapper mapper,
                    @Value("${app.ai.url:http://127.0.0.1:8000}") String url,
                    @Value("${app.ai.internal-secret:}") String secret,
                    @Value("${app.ai.timeout-seconds:90}") int timeoutSeconds) {
        this.mapper = mapper;
        this.secret = secret;
        if (timeoutSeconds < 5 || timeoutSeconds > 180)
            throw new IllegalArgumentException("AI timeout must be 5–180 seconds");
        this.timeoutSeconds = timeoutSeconds;
        URI base = URI.create(url);
        if (!("http".equals(base.getScheme()) || "https".equals(base.getScheme()))
                || base.getHost() == null || base.getUserInfo() != null
                || base.getQuery() != null || base.getFragment() != null
                || !(base.getPath().isEmpty() || base.getPath().equals("/")))
            throw new IllegalArgumentException("AI_SERVICE_URL must be an HTTP(S) origin");
        this.endpoint = base.resolve("/internal/v1/investigations");
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    public void requireConfigured() {
        if (secret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 32
                || secret.chars().anyMatch(c -> c < 33 || c > 126))
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Internal AI service authentication is not configured");
    }

    public int timeoutSeconds() { return timeoutSeconds; }

    public JsonNode investigate(AiInvestigationRequest input) {
        requireConfigured();
        final HttpRequest request;
        try {
            request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("X-Internal-Service-Secret", secret)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(input))).build();
        } catch (Exception e) {
            throw new AiFailure("AI_REQUEST_INVALID");
        }
        // Future timeout covers receiving the entire response, not just connecting.
        // No application-level retry and no redirect to a different origin.
        var pending = http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        try {
            var response = pending.get(timeoutSeconds, TimeUnit.SECONDS);
            int status = response.statusCode();
            if (status != 200) throw new AiFailure(switch (status) {
                case 401, 403 -> "AI_SERVICE_AUTH_FAILED";
                case 429 -> "AI_RATE_LIMITED";
                case 422, 400 -> "AI_REQUEST_REJECTED";
                case 503 -> "AI_UNAVAILABLE";
                case 504 -> "AI_TIMEOUT";
                default -> "AI_UPSTREAM_FAILURE";
            });
            // Trusted internal service publishes a bounded contract; refuse oversized data.
            if (response.body().length > 262144) throw new AiFailure("AI_RESPONSE_INVALID");
            try { return mapper.readTree(response.body()); }
            catch (Exception e) { throw new AiFailure("AI_RESPONSE_INVALID"); }
        } catch (TimeoutException e) {
            pending.cancel(true);
            throw new AiFailure("AI_TIMEOUT");
        } catch (InterruptedException e) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw new AiFailure("AI_INTERRUPTED");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof java.net.http.HttpTimeoutException)
                throw new AiFailure("AI_TIMEOUT");
            throw new AiFailure("AI_UNAVAILABLE");
        }
    }
}
