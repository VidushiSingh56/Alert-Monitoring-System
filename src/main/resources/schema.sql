-- Idempotent schema: runs on every startup, only creates what's missing.

CREATE TABLE IF NOT EXISTS rules (
    id              BIGSERIAL PRIMARY KEY,
    name            TEXT        NOT NULL,
    event_type      TEXT        NOT NULL,
    threshold       INT         NOT NULL,
    window_minutes  INT         NOT NULL,
    severity        TEXT        NOT NULL,
    is_active       BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
    -- updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS events (
    id          BIGSERIAL PRIMARY KEY,
    event_id    UUID        NOT NULL DEFAULT gen_random_uuid(),
    service     TEXT,
    event_type  TEXT        NOT NULL,
    reason      TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    event_status TEXT        NOT NULL
);

-- Idempotency: the database rejects duplicate event_id values, so there is
-- no check-then-insert race. EventService uses ON CONFLICT DO NOTHING to
-- detect and gracefully handle duplicates without throwing an error.
CREATE UNIQUE INDEX IF NOT EXISTS uq_events_event_id ON events (event_id);

CREATE INDEX IF NOT EXISTS idx_events_type_time ON events (event_type, created_at);

-- Pre-aggregated per-minute event tallies, maintained live on ingest. The rule
-- engine's hot path sums a handful of these rows instead of running COUNT(*) over
-- the whole raw-event window, so evaluation cost scales with window length (minutes)
-- rather than with the number of events in the window. See EventService.countInWindow.
CREATE TABLE IF NOT EXISTS event_counts (
    event_type  TEXT        NOT NULL,
    bucket      TIMESTAMPTZ NOT NULL,   -- created_at truncated to the minute
    count       BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (event_type, bucket)    -- also serves the (event_type, bucket-range) read
);

CREATE TABLE IF NOT EXISTS alerts (
    id              BIGSERIAL PRIMARY KEY,
    rule_id         BIGINT      NOT NULL REFERENCES rules (id),
    severity        TEXT        NOT NULL,
    status          TEXT        NOT NULL DEFAULT 'OPEN',
    message         TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    acknowledged_at TIMESTAMPTZ,
    resolved_at     TIMESTAMPTZ
);

-- Idempotency: at most one OPEN alert per rule at any time.
CREATE UNIQUE INDEX IF NOT EXISTS uq_alert_open_per_rule
    ON alerts (rule_id) WHERE status = 'OPEN';

CREATE INDEX IF NOT EXISTS idx_alerts_status_sev ON alerts (status, severity);

CREATE TABLE IF NOT EXISTS notifications (
    id          BIGSERIAL PRIMARY KEY,
    alert_id    BIGINT      NOT NULL REFERENCES alerts (id),
    message     TEXT        NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_notifications_created ON notifications (created_at DESC);

-- Delivery attempts per (notification, channel). One row accumulates retries:
-- status is PENDING while queued/in-flight, SENT on success, FAILED after the
-- retry budget is exhausted. PENDING rows older than a threshold are re-driven
-- on startup for crash recovery.
CREATE TABLE IF NOT EXISTS notification_deliveries (
    id              BIGSERIAL PRIMARY KEY,
    notification_id BIGINT      NOT NULL REFERENCES notifications (id) ON DELETE CASCADE,
    channel         TEXT        NOT NULL,
    status          TEXT        NOT NULL DEFAULT 'PENDING',   -- PENDING | SENT | FAILED
    attempt_count   INT         NOT NULL DEFAULT 0,
    last_error      TEXT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    delivered_at    TIMESTAMPTZ
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_notification_delivery_channel
    ON notification_deliveries (notification_id, channel);
CREATE INDEX IF NOT EXISTS idx_notification_deliveries_status
    ON notification_deliveries (status);
