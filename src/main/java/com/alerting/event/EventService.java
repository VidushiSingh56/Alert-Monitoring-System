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
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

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

    /**
     * Result of an idempotent ingestion attempt.
     *
     * @param event       the inserted or already-existing event
     * @param isDuplicate {@code true} if the event was already present (no new row created)
     */
    public record IngestResult(Event event, boolean isDuplicate) {}

    /**
     * Idempotent event ingestion. Inserts the event with POSTGRESQL
     * ON CONFLICT (event_id) DO NOTHING RETURNING *:
     *
     * <ul>
     *   <li>Returns a row --&gt; new event was inserted (normal path).
     *       Bucket tally is bumped inside the same transaction.</li>
     *   <li>Returns no rows --&gt; event_id already exists (duplicate).
     *       The existing event is fetched and returned; no state changes.</li>
     * </ul>
     *
     * <p>There is no check-then-insert race because the UNIQUE constraint on
     * event_id is the source of truth -- the database decides atomically.
     */
    public IngestResult ingest(String service, String eventType, String reason, UUID eventId) {
        String insertEvent = """
                INSERT INTO events (service, event_type, reason, event_status, event_id)
                VALUES (?, ?, ?, 'INGESTED', COALESCE(CAST(? AS uuid), gen_random_uuid()))
                ON CONFLICT (event_id) DO NOTHING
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

            try (PreparedStatement ps = c.prepareStatement(insertEvent)) {
                ps.setString(1, service);
                ps.setString(2, eventType);
                ps.setString(3, reason);
                ps.setObject(4, eventId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        // New event inserted — proceed with the tally bump and commit.
                        Event event = map(rs);
                        try (PreparedStatement bump = c.prepareStatement(bumpBucket)) {
                            bump.setString(1, eventType);
                            bump.executeUpdate();
                        }
                        c.commit();
                        return new IngestResult(event, false);
                    }
                }
            }

            // ON CONFLICT DO NOTHING returned no rows — event_id already exists.
            // Roll back the no-op transaction and return the persisted event.
            c.rollback();
            Event existing = findByEventId(eventId);
            if (existing == null) {
                throw new RuntimeException(
                        "Inconsistent state: event_id " + eventId + " not found after conflict");
            }
            return new IngestResult(existing, true);
        } catch (SQLException e) {
            rollbackQuietly(c);
            throw new RuntimeException(e);
        } finally {
            closeQuietly(c);
        }
    }

    /** Retrieves a single event by its UUID, or null if not found. */
    public Event findByEventId(UUID eventId) {
        String sql = "SELECT * FROM events WHERE event_id = ?";
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setObject(1, eventId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? map(rs) : null;
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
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
     * Hot-path count using a <b>hybrid</b> strategy that combines pre-aggregated
     * minute buckets with exact boundary counting from raw events.
     *
     * <p><b>Why hybrid?</b> Using only {@code event_counts} (the original approach)
     * is fast but loses sub-minute precision: if an alert is resolved mid-minute,
     * the entire bucket is counted, including events that occurred <em>before</em>
     * the resolution. Using only raw events is exact but requires scanning the
     * full window on every evaluation — expensive at high match rates.
     *
     * <p>The hybrid approach gets the best of both:
     * <ul>
     *   <li><b>Complete minute buckets</b> (those entirely after the boundary)
     *       are summed from {@code event_counts} — O(window_minutes) rows,
     *       regardless of event volume.</li>
     *   <li><b>The single partial minute</b> that contains the boundary is counted
     *       from the raw events table with exact timestamp comparison — at most
     *       1 minute of events scanned, bounded by events-per-minute.</li>
     * </ul>
     *
     * <p>When there is no boundary ({@code after == null}) or the boundary is
     * before the window start, the original bucket-only path is used, preserving
     * existing performance for the common case.
     *
     * @param eventType     the event type to count
     * @param windowMinutes width of the rolling time window
     * @param after         exact timestamp boundary (exclusive); {@code null} = no boundary
     * @return number of matching events
     */
    public long countInWindow(String eventType, int windowMinutes, Instant after) {
        if (after == null) {
            // Fast path: no boundary — entire window is fair game.
            return countBuckets(eventType, windowMinutes, null);
        }

        Instant windowStart = Instant.now().minusSeconds(windowMinutes * 60L);
        if (!after.isAfter(windowStart)) {
            // Boundary predates the window's start — every event in the window
            // is automatically newer than the boundary. Safe to use the fast
            // bucket-only path from the window start.
            return countBuckets(eventType, windowMinutes, null);
        }

        // Hybrid path: after falls within the window.
        // Partition the count into complete-minute buckets + the partial boundary minute.
        OffsetDateTime afterOdt = after.atOffset(ZoneOffset.UTC);
        OffsetDateTime boundaryMinute = afterOdt.truncatedTo(ChronoUnit.MINUTES);

        long completeMinutes = countBucketsAfter(eventType, boundaryMinute);
        long partialMinute   = countRawInRange(eventType, afterOdt, boundaryMinute.plusMinutes(1));

        // Hybrid path: after falls within the window.
        long total = completeMinutes + partialMinute;

        System.out.println("""
        ======== Rule Evaluation ========
        Event Type      : %s
        Window Minutes  : %d
        Current Time    : %s
        Window Start    : %s
        Boundary(after) : %s
        Boundary Minute : %s
        Bucket Count    : %d
        Raw Count       : %d
        Total Count     : %d
        =================================
        """.formatted(
                eventType,
                windowMinutes,
                Instant.now(),
                windowStart,
                after,
                boundaryMinute,
                completeMinutes,
                partialMinute,
                total
        ));

        return total;

    }

    /**
     * Sums pre-aggregated {@code event_counts} buckets for the full rolling window,
     * truncated to minute granularity. Used when sub-minute precision is not needed
     * (no boundary, or boundary before the window start).
     *
     * <p>The lower bound is {@code max(windowStart, after)} rounded <em>down</em>
     * to the minute, so events just before the boundary within the same minute
     * may be included. This is the original behaviour, preserved for the fast path.
     */
    private long countBuckets(String eventType, int windowMinutes, Instant after) {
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

    /**
     * Sums buckets strictly <em>after</em> the given boundary minute. These
     * buckets are complete — every event they represent is guaranteed to be
     * newer than the original {@code after} boundary, so there is no risk of
     * overcounting.
     */
    private long countBucketsAfter(String eventType, OffsetDateTime afterMinute) {
        String sql = """
                SELECT COALESCE(sum(count), 0) FROM event_counts
                WHERE event_type = ?
                  AND bucket > ?
                """;
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, eventType);
            ps.setObject(2, afterMinute);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Counts raw events in the partial boundary minute that fall after the
     * exact boundary timestamp. The caller guarantees that {@code after} is
     * within the rolling window, so {@code created_at > after} is the effective
     * lower bound — no events outside the window can be counted.
     *
     * <p>Scans at most 1 minute of raw events via the index on
     * {@code (event_type, created_at)}.
     */
    private long countRawInRange(String eventType, OffsetDateTime after, OffsetDateTime rangeEnd) {
        String sql = """
                SELECT count(*) FROM events
                WHERE event_type = ?
                  AND created_at > ?
                  AND created_at < ?
                """;
        try (Connection c = Db.conn(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, eventType);
            ps.setObject(2, after);
            ps.setObject(3, rangeEnd);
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
        UUID eventId = rs.getObject("event_id", UUID.class);
        return new Event(
                rs.getLong("id"),
                eventId,
                rs.getString("service"),
                rs.getString("event_type"),
                rs.getString("reason"),
                rs.getString("event_status"),
                createdAt == null ? null : createdAt.toInstant()
        );
    }
}
