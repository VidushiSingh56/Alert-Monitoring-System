package com.alerting.alert;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import com.alerting.config.Db;
import com.alerting.model.Alert;
import com.alerting.model.Rule;

/** Data access + lifecycle transitions for alerts. */
public class AlertService {

    /**
     * Opens an alert for a violated rule. Idempotent: if an OPEN alert already
     * exists for this rule, the partial unique index blocks the insert and we
     * return null (no duplicate, no notification).
     */
    public Alert raiseIfAbsent(Rule rule, String message) {
        String sql = """
                INSERT INTO alerts (rule_id, severity, status, message)
                VALUES (?, ?, 'OPEN', ?)
                ON CONFLICT (rule_id) WHERE status = 'OPEN' DO NOTHING
                RETURNING *
                """;
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, rule.id());
            ps.setString(2, rule.severity());
            ps.setString(3, message);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    /** Lists alerts, optionally filtered by status and/or severity. */
    public List<Alert> findAll(String status, String severity) {
        StringBuilder sql = new StringBuilder("SELECT * FROM alerts WHERE 1 = 1");
        List<Object> params = new ArrayList<>();
        if (status != null && !status.isBlank()) {
            sql.append(" AND status = ?");
            params.add(status);
        }
        if (severity != null && !severity.isBlank()) {
            sql.append(" AND severity = ?");
            params.add(severity);
        }
        sql.append(" ORDER BY created_at DESC");

        List<Alert> out = new ArrayList<>();
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(map(rs));
                }
            }
            return out;
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Boundary for counting fresh events: the most recent alert's latest lifecycle
     * timestamp (resolved_at, else acknowledged_at, else created_at). Resolving an
     * alert thus fully resets the counter — only events after resolution count next.
     * Returns null if the rule has no alerts yet.
     */
public java.time.Instant lastAlertBoundary(long ruleId) {
        String sql = """
                SELECT GREATEST(created_at,
                                COALESCE(acknowledged_at, created_at),
                                COALESCE(resolved_at, created_at)) AS boundary
                FROM alerts
                WHERE rule_id = ?
                ORDER BY created_at DESC
                LIMIT 1
                """;
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, ruleId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? toInstant(rs, "boundary") : null;
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public Alert findById(long id) {
        String sql = "SELECT * FROM alerts WHERE id = ?";
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public Alert acknowledge(long id) {
        return transition(id, "UPDATE alerts SET status = 'ACK', acknowledged_at = now() WHERE id = ? RETURNING *");
    }

    public Alert resolve(long id) {
        return transition(id, "UPDATE alerts SET status = 'RESOLVED', resolved_at = now() WHERE id = ? RETURNING *");
    }

    private Alert transition(long id, String sql) {
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private static Alert map(ResultSet rs) throws SQLException {
        return new Alert(
                rs.getLong("id"),
                rs.getLong("rule_id"),
                rs.getString("severity"),
                rs.getString("status"),
                rs.getString("message"),
                toInstant(rs, "created_at"),
                toInstant(rs, "acknowledged_at"),
                toInstant(rs, "resolved_at")
        );
    }

    private static java.time.Instant toInstant(ResultSet rs, String col) throws SQLException {
        OffsetDateTime odt = rs.getObject(col, OffsetDateTime.class);
        return odt == null ? null : odt.toInstant();
    }
}
