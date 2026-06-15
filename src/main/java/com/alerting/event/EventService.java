package com.alerting.event;

import com.alerting.config.Db;
import com.alerting.model.Event;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** Data access for ingested events. */
public class EventService {

    /** Lists recent events (newest first), optionally filtered by eventType. */
    public List<Event> findRecent(String eventType, int limit) {
        StringBuilder sql = new StringBuilder("SELECT * FROM events");
        boolean filter = eventType != null && !eventType.isBlank();
        if (filter) {
            sql.append(" WHERE event_type = ?");
        }
        sql.append(" ORDER BY created_at DESC LIMIT ?");

        List<Event> out = new ArrayList<>();
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int idx = 1;
            if (filter) {
                ps.setString(idx++, eventType);
            }
            ps.setInt(idx, limit);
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

    public Event ingest(String service, String eventType, String reason) {
        String sql = """
                INSERT INTO events (service, event_type, reason, event_status)
                VALUES (?, ?, ?, 'INGESTED')
                RETURNING *
                """;
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, service);
            ps.setString(2, eventType);
            ps.setString(3, reason);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return map(rs);
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    /** Count of events of this type within the last {@code windowMinutes}. */
    public long countSince(String eventType, int windowMinutes) {
        String sql = """
                SELECT count(*) FROM events
                WHERE event_type = ?
                  AND created_at >= now() - make_interval(mins => ?)
                """;
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, eventType);
            ps.setInt(2, windowMinutes);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private static Event map(ResultSet rs) throws SQLException {
        OffsetDateTime createdAt = rs.getObject("created_at", OffsetDateTime.class);
        return new Event(
                rs.getLong("id"),
                rs.getString("service"),
                rs.getString("event_type"),
                rs.getString("reason"),
                rs.getString("event_status"),
                createdAt == null ? null : createdAt.toInstant()
        );
    }
}
