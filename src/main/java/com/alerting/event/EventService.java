package com.alerting.event;

import com.alerting.config.Db;
import com.alerting.model.Event;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
        String insertEvent = """
                INSERT INTO events (service, event_type, reason, event_status)
                VALUES (?, ?, ?, 'INGESTED')
                RETURNING *
                """;
        // Bump the current minute's tally. One row per (event_type, minute); the very
        // first event of a minute inserts it, the rest increment it.
        String bumpBucket = """
                INSERT INTO event_counts (event_type, bucket, count)
                VALUES (?, date_trunc('minute', now()), 1)
                ON CONFLICT (event_type, bucket)
                DO UPDATE SET count = event_counts.count + 1
                """;
        Connection c = null;
        try {
            c = Db.conn();
            // Event row and its bucket tally must move together: commit both or neither,
            // otherwise the cached counts drift from the raw events (missed/false alerts).
            c.setAutoCommit(false);
            Event event;
            try (PreparedStatement ps = c.prepareStatement(insertEvent)) {
                ps.setString(1, service);
                ps.setString(2, eventType);
                ps.setString(3, reason);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    event = map(rs);
                }
            }
            try (PreparedStatement ps = c.prepareStatement(bumpBucket)) {
                ps.setString(1, eventType);
                ps.executeUpdate();
            }
            c.commit();
            return event;
        } catch (SQLException e) {
            rollbackQuietly(c);
            throw new RuntimeException(e);
        } finally {
            closeQuietly(c);
        }
    }

    /**
     * Counts events of this type within the last {@code windowMinutes}, but only
     * those newer than {@code after} (the last alert's time for this rule). This
     * makes events "spent" once they trigger an alert: after the alert is resolved,
     * only fresh events count toward the next one. Pass {@code after = null} to
     * count the whole window (no prior alert).
     */
    public long countSince(String eventType, int windowMinutes, Instant after) {
        String sql = """
                SELECT count(*) FROM events
                WHERE event_type = ?
                  AND created_at >= now() - make_interval(mins => ?)
                  AND (CAST(? AS timestamptz) IS NULL OR created_at > CAST(? AS timestamptz))
                """;
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, eventType);
            ps.setInt(2, windowMinutes);
            if (after == null) {
                ps.setNull(3, Types.TIMESTAMP_WITH_TIMEZONE);
                ps.setNull(4, Types.TIMESTAMP_WITH_TIMEZONE);
            } else {
                OffsetDateTime odt = after.atOffset(ZoneOffset.UTC);
                ps.setObject(3, odt);
                ps.setObject(4, odt);
            }
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Hot-path count via the pre-aggregated per-minute buckets: sums the ~windowMinutes
     * tally rows for this event type instead of scanning raw events. Counts buckets at or
     * after the later of the window start and {@code after} (the rule's last-alert boundary).
     *
     * <p>The boundary is honored at <b>minute granularity</b>: the bucket containing
     * {@code after} is counted whole, so a few events from earlier in that minute may be
     * included. Acceptable for threshold alerting; use {@link #countSince} where the exact
     * sub-minute boundary matters.
     */
    public long countInWindow(String eventType, int windowMinutes, Instant after) {
        // Lower bound = max(window start, boundary), truncated to the minute. COALESCE with
        // -infinity makes GREATEST fall back to the window start when there's no boundary.
        String sql = """
                SELECT COALESCE(sum(count), 0) FROM event_counts
                WHERE event_type = ?
                  AND bucket >= date_trunc('minute', GREATEST(
                          now() - make_interval(mins => ?),
                          COALESCE(CAST(? AS timestamptz), '-infinity'::timestamptz)))
                """;
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, eventType);
            ps.setInt(2, windowMinutes);
            if (after == null) {
                ps.setNull(3, Types.TIMESTAMP_WITH_TIMEZONE);
            } else {
                ps.setObject(3, after.atOffset(ZoneOffset.UTC));
            }
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private static void rollbackQuietly(Connection c) {
        if (c != null) {
            try {
                c.rollback();
            } catch (SQLException ignore) {
                // best-effort rollback; the original exception is what matters
            }
        }
    }

    private static void closeQuietly(Connection c) {
        if (c != null) {
            try {
                c.setAutoCommit(true); // restore before returning the connection to the pool
                c.close();
            } catch (SQLException ignore) {
                // nothing useful to do on close failure
            }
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
