package com.alerting.rule;

import com.alerting.config.Db;
import com.alerting.model.Rule;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** Data access + logic for alert rules. */
public class RuleService {

    public Rule create(String name, String eventType, int threshold, int windowMinutes, String severity) {
        String sql = """
                INSERT INTO rules (name, event_type, threshold, window_minutes, severity)
                VALUES (?, ?, ?, ?, ?)
                RETURNING *
                """;
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setString(2, eventType);
            ps.setInt(3, threshold);
            ps.setInt(4, windowMinutes);
            ps.setString(5, severity);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return map(rs);
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    /** Lists rules. Active-only by default; soft-deleted rules are hidden unless includeInactive. */
    public List<Rule> findAll(boolean includeInactive) {
        String sql = includeInactive
                ? "SELECT * FROM rules ORDER BY id"
                : "SELECT * FROM rules WHERE is_active = TRUE ORDER BY id";
        List<Rule> out = new ArrayList<>();
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.add(map(rs));
            }
            return out;
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public Rule findById(long id) {
        String sql = "SELECT * FROM rules WHERE id = ?";
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    public List<Rule> findActiveByEventType(String eventType) {
        String sql = "SELECT * FROM rules WHERE event_type = ? AND is_active = TRUE";
        List<Rule> out = new ArrayList<>();
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, eventType);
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

    /** Partial update — only non-null fields are changed (COALESCE keeps existing values). */
    public Rule update(long id, String name, String eventType, Integer threshold,
                       Integer windowMinutes, String severity, Boolean isActive) {
        String sql = """
                UPDATE rules SET
                    name           = COALESCE(?, name),
                    event_type     = COALESCE(?, event_type),
                    threshold      = COALESCE(?, threshold),
                    window_minutes = COALESCE(?, window_minutes),
                    severity       = COALESCE(?, severity),
                    is_active      = COALESCE(?, is_active)
                WHERE id = ?
                RETURNING *
                """;
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setString(2, eventType);
            setNullableInt(ps, 3, threshold);
            setNullableInt(ps, 4, windowMinutes);
            ps.setString(5, severity);
            if (isActive == null) {
                ps.setNull(6, java.sql.Types.BOOLEAN);
            } else {
                ps.setBoolean(6, isActive);
            }
            ps.setLong(7, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    /** Soft delete: keeps the row (alerts may reference it) but stops evaluation. */
    public boolean softDelete(long id) {
        String sql = "UPDATE rules SET is_active = FALSE WHERE id = ?";
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private static void setNullableInt(PreparedStatement ps, int idx, Integer val) throws SQLException {
        if (val == null) {
            ps.setNull(idx, java.sql.Types.INTEGER);
        } else {
            ps.setInt(idx, val);
        }
    }

    private static Rule map(ResultSet rs) throws SQLException {
        OffsetDateTime createdAt = rs.getObject("created_at", OffsetDateTime.class);
        return new Rule(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("event_type"),
                rs.getInt("threshold"),
                rs.getInt("window_minutes"),
                rs.getString("severity"),
                rs.getBoolean("is_active"),
                createdAt == null ? null : createdAt.toInstant()
        );
    }
}
