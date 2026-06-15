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
    service     TEXT,
    event_type  TEXT        NOT NULL,
    reason      TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    event_status TEXT        NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_events_type_time ON events (event_type, created_at);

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

-- CREATE TABLE IF NOT EXISTS notifications (
--     id        BIGSERIAL PRIMARY KEY,
--     alert_id  BIGINT      NOT NULL REFERENCES alerts (id),
--     channel   TEXT        NOT NULL,
--     status    TEXT        NOT NULL,
--     sent_at   TIMESTAMPTZ NOT NULL DEFAULT now()
-- );
