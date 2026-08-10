package com.alerting.notification;

import com.alerting.config.Config;
import com.alerting.config.Db;
import com.alerting.model.Alert;
import com.alerting.model.Notification;
import com.alerting.model.NotificationDelivery;
import com.alerting.notification.channel.NotificationMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Persists a notification per opened alert and hands delivery off to the
 * {@link NotificationDispatcher}. The notification row and its PENDING delivery
 * rows are written in a single transaction; the delivery task is only enqueued
 * <em>after</em> the transaction commits — a rolled-back notification is never
 * delivered. External delivery itself runs on dispatcher worker threads, never
 * on the event-consumer thread.
 */
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationDispatcher dispatcher;
    private final NotificationDeliveryStore deliveryStore;
    private final String dashboardUrl;

    public NotificationService(NotificationDispatcher dispatcher, NotificationDeliveryStore deliveryStore) {
        this(dispatcher, deliveryStore, Config.env("NOTIFICATION_DASHBOARD_URL", "http://localhost:5173"));
    }

    /** Visible for testing. */
    public NotificationService(NotificationDispatcher dispatcher, NotificationDeliveryStore deliveryStore,
                               String dashboardUrl) {
        this.dispatcher = dispatcher;
        this.deliveryStore = deliveryStore;
        this.dashboardUrl = dashboardUrl;
    }

    /**
     * Persists the notification and queues external delivery. Idempotent at the
     * alert level: the caller only invokes this for a newly-opened alert.
     */
    public void send(Alert alert) {
        long notificationId = insertNotificationAndPending(alert);
        dispatcher.dispatch(notificationId, toMessage(alert));
    }

    /**
     * Writes the notification row plus one PENDING delivery row per enabled
     * channel in a single transaction. Delivery is never enqueued unless this
     * commits.
     */
    private long insertNotificationAndPending(Alert alert) {
        String sql = "INSERT INTO notifications (alert_id, message) VALUES (?, ?) RETURNING id";
        Connection c = null;
        try {
            c = Db.conn();
            c.setAutoCommit(false);
            long notificationId;
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setLong(1, alert.id());
                ps.setString(2, String.format("[%s] %s", alert.severity(), alert.message()));
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    notificationId = rs.getLong(1);
                }
            }
            deliveryStore.insertPending(c, notificationId, dispatcher.enabledChannelIds());
            c.commit();
            return notificationId;
        } catch (SQLException e) {
            rollbackQuietly(c);
            throw new RuntimeException("Failed to persist notification for alert " + alert.id(), e);
        } finally {
            closeQuietly(c);
        }
    }

    private NotificationMessage toMessage(Alert alert) {
        String full = alert.message() == null ? "" : alert.message();
        String title = full.contains(":") ? full.substring(0, full.indexOf(':')).trim() : full;
        return new NotificationMessage(
                alert.id(),
                alert.severity(),
                title.isEmpty() ? "Alert opened" : title,
                full,
                dashboardUrl + "/alerts/" + alert.id()
        );
    }

    public List<Notification> findRecent(int limit) {
        String sql = "SELECT * FROM notifications ORDER BY created_at DESC LIMIT ?";
        List<Notification> out = new ArrayList<>();
        List<Long> ids = new ArrayList<>();
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long id = rs.getLong("id");
                    ids.add(id);
                    OffsetDateTime createdAt = rs.getObject("created_at", OffsetDateTime.class);
                    out.add(new Notification(
                            id,
                            rs.getLong("alert_id"),
                            rs.getString("message"),
                            createdAt == null ? null : createdAt.toInstant()
                    ));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }

        if (!ids.isEmpty()) {
            Map<Long, List<NotificationDelivery>> byId = deliveryStore.findByNotificationIds(ids);
            return out.stream()
                    .map(n -> new Notification(n.id(), n.alertId(), n.message(), n.createdAt(),
                            byId.getOrDefault(n.id(), List.of())))
                    .toList();
        }
        return out;
    }

    private static void rollbackQuietly(Connection c) {
        if (c != null) {
            try {
                c.rollback();
            } catch (SQLException ignore) {
            }
        }
    }

    private static void closeQuietly(Connection c) {
        if (c != null) {
            try {
                c.setAutoCommit(true);
                c.close();
            } catch (SQLException ignore) {
            }
        }
    }
}
