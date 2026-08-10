package com.alerting.notification;

import com.alerting.DbTestSupport;
import com.alerting.config.Db;
import com.alerting.model.Alert;
import com.alerting.model.Notification;
import com.alerting.notification.channel.ConsoleNotificationChannel;
import com.alerting.notification.channel.NotificationChannel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end (DB + async delivery) test of {@link NotificationService} using the
 * console channel. Requires a live local Postgres; skipped otherwise.
 */
class NotificationServiceTest {

    private static NotificationDeliveryStore store;
    private static NotificationDispatcher dispatcher;
    private NotificationService service;
    private long ruleId;
    private long alertId;

    @BeforeAll
    static void initDb() {
        DbTestSupport.requirePostgres();
        store = new NotificationDeliveryStore();
        List<NotificationChannel> channels = List.of(new ConsoleNotificationChannel());
        dispatcher = new NotificationDispatcher(channels, store, 2, 100, 3, 5, 50_000, 50_000);
    }

    @BeforeEach
    void setUp() {
        service = new NotificationService(dispatcher, store, "http://localhost:5173");
        ruleId = DbTestSupport.insertRule("NotificationServiceRule");
        alertId = DbTestSupport.insertAlert(ruleId);
    }

    @AfterEach
    void tearDown() {
        DbTestSupport.cleanup(ruleId, alertId);
    }

    private Alert alert() {
        return new Alert(alertId, ruleId, "HIGH", "OPEN",
                "NotificationServiceRule: 4 events of 'PAYMENT_DECLINED' in 5 min (threshold 3)",
                java.time.Instant.now(), null, null);
    }

    @Test
    void sendPersistsNotificationAndPendingDeliveriesThenDelivers() {
        service.send(alert());

        Notification notification = findNotification();
        assertEquals(alertId, notification.alertId());
        assertTrue(notification.message().startsWith("[HIGH]"));

        // Delivery row exists immediately (PENDING or already delivered async).
        assertEquals(1, notification.deliveries().size());
        assertEquals("console", notification.deliveries().get(0).channel());
        assertTrue(List.of("PENDING", "SENT").contains(notification.deliveries().get(0).status()));

        // Poll until the async console delivery completes.
        waitUntilSent(notification.id());
        Notification delivered = findNotification();
        assertEquals("SENT", delivered.deliveries().get(0).status());
        assertTrue(delivered.deliveries().get(0).attemptCount() >= 1);
    }

    @Test
    void findRecentAttachesDeliveries() {
        service.send(alert());

        List<Notification> recent = service.findRecent(10);
        assertTrue(recent.stream().anyMatch(n -> n.alertId() == alertId && !n.deliveries().isEmpty()));
    }

    private Notification findNotification() {
        List<Notification> recent = service.findRecent(20);
        return recent.stream()
                .filter(n -> n.alertId() == alertId)
                .findFirst()
                .orElseThrow(() -> new AssertionError("notification not found for alert " + alertId));
    }

    private void waitUntilSent(long notificationId) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            Notification n = service.findRecent(100).stream()
                    .filter(x -> x.id() == notificationId)
                    .findFirst()
                    .orElse(null);
            if (n != null && !n.deliveries().isEmpty() && "SENT".equals(n.deliveries().get(0).status())) {
                return;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        throw new AssertionError("delivery did not reach SENT within 5s");
    }
}
