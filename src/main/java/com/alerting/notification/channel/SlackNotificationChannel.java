package com.alerting.notification.channel;

import com.alerting.config.Config;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Slack delivery via an Incoming Webhook.
 *
 * <p>Configuration (env vars):
 * <ul>
 *   <li>{@code SLACK_WEBHOOK_URL} — the incoming webhook URL (secret; never logged).</li>
 *   <li>{@code NOTIFICATION_HTTP_CONNECT_TIMEOUT_MS} (default 5000)</li>
 *   <li>{@code NOTIFICATION_HTTP_REQUEST_TIMEOUT_MS} (default 10000)</li>
 * </ul>
 *
 * <p>Failure classification:
 * <ul>
 *   <li>2xx — success (optional response {@code ts} is captured as the provider reference).</li>
 *   <li>429 — retryable, honors {@code Retry-After} when present.</li>
 *   <li>5xx / network error / timeout — retryable.</li>
 *   <li>4xx (bad/revoked webhook, malformed payload) — non-retryable.</li>
 * </ul>
 */
public class SlackNotificationChannel implements NotificationChannel {

    private static final Logger log = LoggerFactory.getLogger(SlackNotificationChannel.class);

    private static final int DEFAULT_CONNECT_TIMEOUT_MS = 5_000;
    private static final int DEFAULT_REQUEST_TIMEOUT_MS = 10_000;

    private final ObjectMapper mapper = new ObjectMapper();
    private final String webhookUrl;
    private final HttpClient client;
    private final int requestTimeoutMs;

    public SlackNotificationChannel() {
        this(Config.env("SLACK_WEBHOOK_URL", ""),
                Config.envInt("NOTIFICATION_HTTP_CONNECT_TIMEOUT_MS", DEFAULT_CONNECT_TIMEOUT_MS),
                Config.envInt("NOTIFICATION_HTTP_REQUEST_TIMEOUT_MS", DEFAULT_REQUEST_TIMEOUT_MS));
    }

    /** Visible for testing: injects the webhook URL and timeouts directly. */
    public SlackNotificationChannel(String webhookUrl, int connectTimeoutMs, int requestTimeoutMs) {
        this.webhookUrl = webhookUrl == null ? "" : webhookUrl;
        this.requestTimeoutMs = requestTimeoutMs;
        this.client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .build();
    }

    @Override
    public String id() {
        return "slack";
    }

    @Override
    public boolean isConfigured() {
        return !webhookUrl.isBlank();
    }

    @Override
    public DeliveryResult send(NotificationMessage message) throws NotificationChannelException {
        if (!isConfigured()) {
            throw new NotificationChannelException(false, -1, "Slack webhook URL not configured");
        }
        try {
            String body = buildPayload(message);
            HttpRequest request = HttpRequest.newBuilder(URI.create(webhookUrl))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofMillis(requestTimeoutMs))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                return DeliveryResult.ok(extractTs(response.body()));
            }
            if (response.statusCode() == 429) {
                long retryAfter = parseRetryAfter(response.headers().firstValue("Retry-After").orElse(null));
                throw new NotificationChannelException(true, 429, retryAfter,
                        "Slack rate-limited (429)" + (retryAfter >= 0 ? ", retry in " + retryAfter + "ms" : ""));
            }
            boolean retryable = response.statusCode() >= 500;
            String reason = truncate(response.body(), 200);
            throw new NotificationChannelException(retryable, response.statusCode(),
                    "Slack webhook returned HTTP " + response.statusCode() + (reason.isBlank() ? "" : ": " + reason));
        } catch (NotificationChannelException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NotificationChannelException(true, -1, -1, "Interrupted while delivering to Slack", e);
        } catch (java.io.IOException e) {
            // HttpTimeoutException is an IOException, so a single catch covers both.
            throw new NotificationChannelException(true, -1, -1, "Network error delivering to Slack: " + e.getMessage(), e);
        }
    }

    /** Builds a Slack blocks payload. The webhook URL is never part of the payload. */
    String buildPayload(NotificationMessage message) {
        try {
            String title = truncate(String.format("[%s] %s", message.severity(), message.title()), 150);
            Map<String, Object> payload = Map.of(
                    "blocks", List.of(
                            Map.of("type", "header", "text", Map.of("type", "plain_text", "text", title)),
                            Map.of("type", "section", "text", Map.of("type", "mrkdwn", "text", message.body())),
                            Map.of("type", "context", "elements", List.of(
                                    Map.of("type", "mrkdwn",
                                            "text", contextLine(message)))
                            )
                    )
            );
            return mapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize Slack payload", e);
        }
    }

    private String contextLine(NotificationMessage message) {
        String line = "alert #" + message.alertId();
        if (message.dashboardUrl() != null && !message.dashboardUrl().isBlank()) {
            line += " · <" + message.dashboardUrl() + "|Open dashboard>";
        }
        return line;
    }

    private static long parseRetryAfter(String header) {
        if (header == null || header.isBlank()) {
            return -1;
        }
        try {
            return Long.parseLong(header.trim()) * 1000L;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private String extractTs(String body) {
        try {
            if (body == null || body.isBlank()) {
                return null;
            }
            JsonNode root = mapper.readTree(body);
            JsonNode ts = root.get("ts");
            return ts == null || ts.isNull() ? null : ts.asText();
        } catch (Exception e) {
            return null;
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
