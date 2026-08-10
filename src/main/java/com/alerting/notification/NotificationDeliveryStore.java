package com.alerting.notification;

import com.alerting.config.Db;
import com.alerting.model.NotificationDelivery;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Data access for {@code notification_deliveries}. */
public class NotificationDeliveryStore {

    /**
     * Creates one PENDING delivery row per channel. Must run inside the same
     * transaction that inserted the notification so a rolled-back notification
     * never leaves orphaned delivery records (or worse, triggers a send).
     */
    public void insertPending(Connection c, long notificationId, List<String> channels) throws SQLException {
        String sql = """
                INSERT INTO notification_deliveries (notification_id, channel, status)
                VALUES (?, ?, 'PENDING')
                ON CONFLICT (notification_id, channel) DO NOTHING
                """;
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (String channel : channels) {
                ps.setLong(1, notificationId);
                ps.setString(2, channel);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /** Records a delivery attempt outcome. {@code deliveredAt} only set on success. */
    public void updateStatus(long id, String status, int attemptCount, String lastError, Instant deliveredAt) {
        String sql = """
                UPDATE notification_deliveries
                SET status = ?, attempt_count = ?, last_error = ?, delivered_at = ?, updated_at = now()
                WHERE id = ?
                """;
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setInt(2, attemptCount);
            if (lastError == null) {
                ps.setNull(3, java.sql.Types.VARCHAR);
            } else {
                ps.setString(3, lastError);
            }
            if (deliveredAt == null) {
                ps.setNull(4, java.sql.Types.TIMESTAMP_WITH_TIMEZONE);
            } else {
                ps.setObject(4, OffsetDateTime.ofInstant(deliveredAt, java.time.ZoneOffset.UTC));
            }
            ps.setLong(5, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to update notification delivery " + id, e);
        }
    }

    /**
     * Claims a delivery row for execution by refreshing its {@code updated_at}.
     * Prevents a just-enqueued PENDING row from being picked up by the startup
     * re-drive scan.
     */
    public void claim(long id) {
        String sql = "UPDATE notification_deliveries SET updated_at = now() WHERE id = ?";
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to claim notification delivery " + id, e);
        }
    }

    /** Loads deliveries for a single notification. */
    public List<NotificationDelivery> findByNotificationId(long notificationId) {
        return findByNotificationIds(List.of(notificationId)).getOrDefault(notificationId, List.of());
    }

    /** Loads deliveries for many notifications, keyed by notification id. */
    public Map<Long, List<NotificationDelivery>> findByNotificationIds(List<Long> notificationIds) {
        Map<Long, List<NotificationDelivery>> out = new LinkedHashMap<>();
        if (notificationIds.isEmpty()) {
            return out;
        }
        String sql = """
                SELECT * FROM notification_deliveries
                WHERE notification_id = ANY (?)
                ORDER BY id
                """;
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setArray(1, c.createArrayOf("bigint", notificationIds.toArray()));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long nid = rs.getLong("notification_id");
                    out.computeIfAbsent(nid, k -> new ArrayList<>()).add(map(rs));
                }
            }
            return out;
        } catch (SQLException e) {
            throw new RuntimeException("Failed to load notification deliveries", e);
        }
    }

    /**
     * Stale PENDING deliveries eligible for startup re-drive: still pending after
     * {@code staleOlderThanMillis} and within the retry budget. Joins to the alert
     * so the message can be rebuilt without touching the notification service.
     */
    public List<Redelivery> findPendingForRetry(long staleOlderThanMillis, int maxAttempts) {
        String sql = """
                SELECT d.id AS delivery_id, d.notification_id, d.channel, d.attempt_count,
                       a.id AS alert_id, a.severity, n.message
                FROM notification_deliveries d
                JOIN notifications n ON n.id = d.notification_id
                JOIN alerts a ON a.id = n.alert_id
                WHERE d.status = 'PENDING'
                  AND d.attempt_count < ?
                  AND d.updated_at < now() - (? * interval '1 millisecond')
                ORDER BY d.updated_at
                LIMIT 1000
                """;
        List<Redelivery> out = new ArrayList<>();
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, maxAttempts);
            ps.setLong(2, staleOlderThanMillis);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Redelivery(
                            rs.getLong("delivery_id"),
                            rs.getLong("notification_id"),
                            rs.getString("channel"),
                            rs.getInt("attempt_count"),
                            rs.getLong("alert_id"),
                            rs.getString("severity"),
                            rs.getString("message")
                    ));
                }
            }
            return out;
        } catch (SQLException e) {
            throw new RuntimeException("Failed to find pending deliveries for retry", e);
        }
    }

    private static NotificationDelivery map(ResultSet rs) throws SQLException {
        return new NotificationDelivery(
                rs.getLong("id"),
                rs.getLong("notification_id"),
                rs.getString("channel"),
                rs.getString("status"),
                rs.getInt("attempt_count"),
                rs.getString("last_error"),
                toInstant(rs, "created_at"),
                toInstant(rs, "updated_at"),
                toInstant(rs, "delivered_at")
        );
    }

    private static Instant toInstant(ResultSet rs, String col) throws SQLException {
        OffsetDateTime odt = rs.getObject(col, OffsetDateTime.class);
        return odt == null ? null : odt.toInstant();
    }

    /** A stale PENDING delivery plus the alert context needed to re-send it. */
    public record Redelivery(
            long deliveryId,
            long notificationId,
            String channel,
            int attemptCount,
            long alertId,
            String severity,
            String message
    ) {
    }
}
