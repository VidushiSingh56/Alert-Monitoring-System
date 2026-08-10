package com.alerting.notification.channel;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests the Slack channel against a fake webhook endpoint using the JDK HttpServer. */
class SlackNotificationChannelTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer server;
    private String webhookUrl;

    private int lastStatus = 200;
    private Map<String, String> lastHeaders = Map.of();
    private String lastBody = "{\"ok\":true,\"ts\":\"123.456\"}";
    private String lastRequestPayload;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
        webhookUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        lastRequestPayload = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        for (Map.Entry<String, String> h : lastHeaders.entrySet()) {
            exchange.getResponseHeaders().add(h.getKey(), h.getValue());
        }
        byte[] bytes = lastBody.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(lastStatus, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private SlackNotificationChannel channel() {
        return new SlackNotificationChannel(webhookUrl, 1000, 2000);
    }

    private NotificationMessage message() {
        return new NotificationMessage(42, "HIGH", "HighPaymentDeclines",
                "HighPaymentDeclines: 5 events of 'PAYMENT_DECLINED' in 5 min (threshold 3)",
                "http://localhost:5173/alerts/42");
    }

    @Test
    void deliversOn2xxAndCapturesProviderReference() throws Exception {
        lastBody = "{\"ok\":true,\"ts\":\"1700000000.000001\"}";
        DeliveryResult result = channel().send(message());
        assertNotNull(result.providerReference());
        assertEquals("1700000000.000001", result.providerReference());
    }

    @Test
    void isNotConfiguredWithoutUrl() {
        assertFalse(new SlackNotificationChannel("", 1000, 2000).isConfigured());
        assertTrue(new SlackNotificationChannel("https://hooks.slack.com/xxx", 1000, 2000).isConfigured());
    }

    @Test
    void rateLimitIsRetryableAndHonorsRetryAfter() {
        lastStatus = 429;
        lastHeaders = Map.of("Retry-After", "2");
        NotificationChannelException e = assertThrows(NotificationChannelException.class,
                () -> channel().send(message()));
        assertTrue(e.isRetryable());
        assertEquals(429, e.getHttpStatus());
        assertEquals(2000L, e.getSuggestedRetryDelay());
    }

    @Test
    void serverErrorIsRetryable() {
        lastStatus = 500;
        NotificationChannelException e = assertThrows(NotificationChannelException.class,
                () -> channel().send(message()));
        assertTrue(e.isRetryable());
        assertEquals(500, e.getHttpStatus());
    }

    @Test
    void badRequestIsNotRetryable() {
        lastStatus = 400;
        NotificationChannelException e = assertThrows(NotificationChannelException.class,
                () -> channel().send(message()));
        assertFalse(e.isRetryable());
        assertEquals(400, e.getHttpStatus());
    }

    @Test
    void revokedWebhookIsNotRetryable() {
        lastStatus = 404;
        NotificationChannelException e = assertThrows(NotificationChannelException.class,
                () -> channel().send(message()));
        assertFalse(e.isRetryable());
    }

    @Test
    void payloadContainsSeverityTitleAndNeverTheWebhookUrl() throws Exception {
        lastBody = "{\"ok\":true}";
        channel().send(message());
        assertNotNull(lastRequestPayload);
        JsonNode root = mapper.readTree(lastRequestPayload);
        String blocks = root.toString();
        assertTrue(blocks.contains("[HIGH] HighPaymentDeclines"));
        assertTrue(blocks.contains("PAYMENT_DECLINED"));
        assertTrue(blocks.contains("alert #42"));
        assertFalse(blocks.contains(webhookUrl));
    }

    @Test
    void unreachableEndpointSurfacesAsRetryableNetworkError() {
        SlackNotificationChannel deadChannel = new SlackNotificationChannel("http://127.0.0.1:1/webhook", 100, 100);
        NotificationChannelException e = assertThrows(NotificationChannelException.class,
                () -> deadChannel.send(message()));
        assertTrue(e.isRetryable());
        assertEquals(-1, e.getHttpStatus());
        deadChannel.close();
    }
}
