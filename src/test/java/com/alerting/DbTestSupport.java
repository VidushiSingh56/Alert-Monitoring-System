package com.alerting;

import com.alerting.config.Db;
import org.junit.jupiter.api.Assumptions;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Helpers for tests that need a live local Postgres; they skip when unavailable. */
public final class DbTestSupport {

    private DbTestSupport() {
    }

    /** Initializes the schema; skips the test class if Postgres is not reachable. */
    public static void requirePostgres() {
        try {
            Db.init();
        } catch (Exception e) {
            Assumptions.assumeTrue(false, "Local Postgres unavailable — skipping: " + e.getMessage());
        }
    }

    public static long insertRule(String name) {
        String sql = """
                INSERT INTO rules (name, event_type, threshold, window_minutes, severity, is_active)
                VALUES (?, 'PAYMENT_DECLINED', 3, 5, 'HIGH', TRUE)
                RETURNING id
                """;
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public static long insertAlert(long ruleId) {
        String sql = """
                INSERT INTO alerts (rule_id, severity, status, message)
                VALUES (?, 'HIGH', 'OPEN', 'test alert')
                RETURNING id
                """;
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, ruleId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public static long insertNotification(long alertId) {
        String sql = "INSERT INTO notifications (alert_id, message) VALUES (?, 'test notification') RETURNING id";
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, alertId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public static void cleanup(long ruleId, long alertId) {
        String sql = "DELETE FROM notifications WHERE alert_id = ?";
        try (Connection c = Db.conn()) {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setLong(1, alertId);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM alerts WHERE id = ?")) {
                ps.setLong(1, alertId);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM rules WHERE id = ?")) {
                ps.setLong(1, ruleId);
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }
}
