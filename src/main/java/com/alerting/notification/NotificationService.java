package com.alerting.notification;

import com.alerting.config.Db;
import com.alerting.model.Alert;
import com.alerting.model.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Persists a notification per opened alert (and logs it). Message queues /
 * websockets remain out of scope; the frontend reads notifications via GET.
 */
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    public void send(Alert alert) {
        String message = String.format("[%s] %s", alert.severity(), alert.message());
        log.info("NOTIFY alert#{} rule#{}: {}", alert.id(), alert.ruleId(), message);

        String sql = "INSERT INTO notifications (alert_id, message) VALUES (?, ?)";
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, alert.id());
            ps.setString(2, message);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public List<Notification> findRecent(int limit) {
        String sql = "SELECT * FROM notifications ORDER BY created_at DESC LIMIT ?";
        List<Notification> out = new ArrayList<>();
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    OffsetDateTime createdAt = rs.getObject("created_at", OffsetDateTime.class);
                    out.add(new Notification(
                            rs.getLong("id"),
                            rs.getLong("alert_id"),
                            rs.getString("message"),
                            createdAt == null ? null : createdAt.toInstant()
                    ));
                }
            }
            return out;
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }
}
