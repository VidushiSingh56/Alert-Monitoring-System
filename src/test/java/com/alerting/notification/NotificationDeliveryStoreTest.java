package com.alerting.notification;

import com.alerting.DbTestSupport;
import com.alerting.config.Db;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DB-backed tests for {@link NotificationDeliveryStore}. Requires a live local
 * Postgres (schema auto-created by {@link Db#init()}); skipped otherwise.
 */
class NotificationDeliveryStoreTest {

    private static NotificationDeliveryStore store;
    private long ruleId;
    private long alertId;
    private long notificationId;

    @BeforeAll
    static void initDb() {
        DbTestSupport.requirePostgres();
        store = new NotificationDeliveryStore();
    }

    @BeforeEach
    void insertFixtures() {
        ruleId = DbTestSupport.insertRule("DeliveryStoreRule");
        alertId = DbTestSupport.insertAlert(ruleId);
        notificationId = DbTestSupport.insertNotification(alertId);
    }

    @AfterEach
    void cleanFixtures() {
        DbTestSupport.cleanup(ruleId, alertId);
    }

    @Test
    void insertPendingCreatesRowsPerChannel() throws SQLException {
        try (Connection c = Db.conn()) {
            c.setAutoCommit(false);
            store.insertPending(c, notificationId, List.of("console", "slack"));
            c.commit();
        }

        List<com.alerting.model.NotificationDelivery> rows = store.findByNotificationId(notificationId);
        assertEquals(2, rows.size());
        assertTrue(rows.stream().anyMatch(r -> r.channel().equals("console")));
        assertTrue(rows.stream().anyMatch(r -> r.channel().equals("slack")));
        assertTrue(rows.stream().allMatch(r -> r.status().equals("PENDING")));
        assertTrue(rows.stream().allMatch(r -> r.attemptCount() == 0));
    }

    @Test
    void updateStatusRecordsSentWithDeliveredAt() throws SQLException {
        long deliveryId;
        try (Connection c = Db.conn()) {
            c.setAutoCommit(false);
            store.insertPending(c, notificationId, List.of("console"));
            c.commit();
            deliveryId = store.findByNotificationId(notificationId).get(0).id();
        }

        store.updateStatus(deliveryId, "SENT", 2, null, Instant.now());

        com.alerting.model.NotificationDelivery row = store.findByNotificationId(notificationId).get(0);
        assertEquals("SENT", row.status());
        assertEquals(2, row.attemptCount());
        assertNotNull(row.deliveredAt());
    }

    @Test
    void updateStatusRecordsFailedWithError() throws SQLException {
        long deliveryId;
        try (Connection c = Db.conn()) {
            c.setAutoCommit(false);
            store.insertPending(c, notificationId, List.of("slack"));
            c.commit();
            deliveryId = store.findByNotificationId(notificationId).get(0).id();
        }

        store.updateStatus(deliveryId, "FAILED", 3, "HTTP 500 — upstream unavailable", null);

        com.alerting.model.NotificationDelivery row = store.findByNotificationId(notificationId).get(0);
        assertEquals("FAILED", row.status());
        assertEquals(3, row.attemptCount());
        assertEquals("HTTP 500 — upstream unavailable", row.lastError());
    }

    @Test
    void findPendingForRetryReturnsOnlyStaleRowsWithinBudget() throws SQLException {
        long freshId;
        long staleId;
        try (Connection c = Db.conn()) {
            c.setAutoCommit(false);
            store.insertPending(c, notificationId, List.of("console", "slack"));
            c.commit();
            List<com.alerting.model.NotificationDelivery> rows = store.findByNotificationId(notificationId);
            freshId = rows.stream().filter(r -> r.channel().equals("console")).findFirst().get().id();
            staleId = rows.stream().filter(r -> r.channel().equals("slack")).findFirst().get().id();
        }

        // Make the "slack" row stale and past the attempt budget, the "console" row only stale.
        String age = "UPDATE notification_deliveries SET updated_at = now() - interval '2 minutes' WHERE id = ?";
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(age)) {
            ps.setLong(1, freshId);
            ps.executeUpdate();
            ps.setLong(1, staleId);
            ps.executeUpdate();
        }

        List<NotificationDeliveryStore.Redelivery> pending = store.findPendingForRetry(60_000, 3);
        // Both rows are stale; the console row is within budget (attempt 0 < 3) and eligible.
        assertTrue(pending.stream().anyMatch(r -> r.deliveryId() == freshId));

        // Bump the slack row's attempts past the budget -> excluded.
        try (Connection c = Db.conn();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE notification_deliveries SET attempt_count = 5 WHERE id = ?")) {
            ps.setLong(1, staleId);
            ps.executeUpdate();
        }
        List<NotificationDeliveryStore.Redelivery> after = store.findPendingForRetry(60_000, 3);
        assertTrue(after.stream().noneMatch(r -> r.deliveryId() == staleId));
    }

    @Test
    void rolledBackTransactionPersistsNoDeliveries() throws SQLException {
        Connection c = Db.conn();
        try {
            c.setAutoCommit(false);
            store.insertPending(c, notificationId, List.of("console"));
            c.rollback();
        } finally {
            c.setAutoCommit(true);
            c.close();
        }

        assertTrue(store.findByNotificationId(notificationId).isEmpty());
    }
}
