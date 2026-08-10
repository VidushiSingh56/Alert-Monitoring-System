# API Reference

This document summarizes the implemented REST API for the Alert Monitoring System. It is intentionally written as an implementation-oriented reference rather than a duplicate of the OpenAPI specification.

**Base URL:** `http://localhost:7070`

---

# Common Behavior

- The API is implemented using **Javalin**.
- JSON is returned for successful responses and error payloads.
- No authentication is currently enforced.
- CORS is enabled for local development.
- PostgreSQL is the system of record for rules, events, alerts, notifications, and aggregated event counts.
- Event ingestion is **asynchronous**: events are persisted and aggregated on the HTTP request path, then published to an in-memory queue and evaluated by a background consumer (rule evaluation, alert generation, and notification persistence run after the response returns).
- Event ingestion is **idempotent**. Duplicate deliveries identified by `eventId` are acknowledged successfully but skipped before rule evaluation.
- Notification delivery is **asynchronous**: delivery runs on a dedicated bounded worker pool (`notification-delivery-*` threads) and is decoupled from the event consumer, which never blocks on external HTTP calls. Delivery attempts are persisted to `notification_deliveries` with status `PENDING` / `SENT` / `FAILED`, attempt counts, and error details.

---

# System Endpoints

| Method | Endpoint | Purpose | Request | Response | Validation | Possible Errors | Related Services |
|----------|----------|----------|----------|----------|------------|-----------------|------------------|
| GET | `/health` | Service liveness check | None | `{"status":"UP"}` | None | None | `App` |
| GET | `/dashboard` | Dashboard summary metrics | None | `openAlerts`, `resolvedAlerts`, `activeRules`, `eventsLastHour` | None | None | `DashboardController`, `DashboardService` |
| GET | `/internal/cache` | Rule cache diagnostics | None | Cache metrics | None | None | `RuleCache`, `RuleService` |

---

# Rule Endpoints

| Method | Endpoint | Purpose | Request | Response | Validation | Possible Errors | Related Services |
|----------|----------|----------|----------|----------|------------|-----------------|------------------|
| POST | `/rules` | Create rule | `name`, `eventType`, `threshold`, `windowMinutes`, `severity` | `201 Created` + Rule | All required | `400` | `RuleController`, `RuleService` |
| GET | `/rules` | List rules | Optional `includeInactive=true` | Rule list | None | None | `RuleController`, `RuleService` |
| GET | `/rules/{id}` | Get rule | Path parameter | Rule | Numeric ID | `404` | `RuleController`, `RuleService` |
| PUT | `/rules/{id}` | Partial update | Any subset of fields | Updated rule | Numeric ID | `404` | `RuleController`, `RuleService` |
| DELETE | `/rules/{id}` | Soft delete | Path parameter | Deleted status | Numeric ID | `404` | `RuleController`, `RuleService` |

## Rule Object

```text
id
name
eventType
threshold
windowMinutes
severity
isActive
createdAt
```

---

# Event Endpoints

| Method | Endpoint | Purpose | Request | Response | Validation | Possible Errors | Related Services |
|----------|----------|----------|----------|----------|------------|-----------------|------------------|
| POST | `/events` | Ingest a business event. New events are persisted, aggregated, and published to the queue for asynchronous rule evaluation. Duplicate deliveries (same `eventId`) are acknowledged but skipped. | `service` (optional), `eventType` (required), `reason` (optional), `eventId` (optional UUID) | `201 Created` for new events, `200 OK` for duplicate deliveries | `eventType` required | `400` | `EventController`, `EventService`, `RuleEngine` |
| GET | `/events` | List recent events | Optional `eventType`, `limit` | Event list | `limit` integer | None | `EventController`, `EventService` |

## Event Object

```text
id
eventId
service
eventType
reason
eventStatus
createdAt
```

## Event Ingestion Behavior

Each logical business event is identified by a UUID (`eventId`).

When an event is received:

- If the event is new:
  - Persist the event.
  - Update the minute-level aggregation bucket.
  - Publish the event to the queue (the HTTP response returns here).
  - The background consumer then runs rule evaluation and generates alerts/notifications if thresholds are exceeded.
- If the event is a duplicate:
  - Return the existing event.
  - Skip persistence.
  - Skip bucket updates.
  - Skip queue publication / rule evaluation / alert / notification generation.

This guarantees **exactly-once processing semantics** for logical business events despite duplicate deliveries.

---

# Alert Endpoints

| Method | Endpoint | Purpose | Request | Response | Validation | Possible Errors | Related Services |
|----------|----------|----------|----------|----------|------------|-----------------|------------------|
| GET | `/alerts` | List alerts | Optional `status`, `severity` | Alert list | None | None | `AlertController`, `AlertService` |
| GET | `/alerts/{id}` | Get alert | Path parameter | Alert | Numeric ID | `404` | `AlertController`, `AlertService` |
| PATCH | `/alerts/{id}/acknowledge` | Acknowledge alert | Path parameter | Updated alert | Numeric ID | `404` | `AlertController`, `AlertService` |
| PATCH | `/alerts/{id}/resolve` | Resolve alert | Path parameter | Updated alert | Numeric ID | `404` | `AlertController`, `AlertService` |

## Alert Object

```text
id
ruleId
severity
status
message
createdAt
acknowledgedAt
resolvedAt
```

---

# Notification Endpoints

| Method | Endpoint | Purpose | Request | Response | Validation | Possible Errors | Related Services |
|----------|----------|----------|----------|----------|------------|-----------------|------------------|
| GET | `/notifications` | List notifications, each with per-channel delivery status | Optional `limit` | Notification list incl. `deliveries[]` | `limit` integer | None | `NotificationController`, `NotificationService` |

## Notification Object

```text
id
alertId
message
createdAt
deliveries[]          // per-channel delivery status
```

## NotificationDelivery Object

```text
id
notificationId
channel              // "console" | "slack" (extensible)
status               // PENDING | SENT | FAILED
attemptCount
lastError
createdAt
updatedAt
deliveredAt
```

## Delivery Behavior

- When an alert is opened, `NotificationService` persists the notification row **and** one `PENDING` delivery row per enabled channel in a single transaction. Delivery tasks are enqueued to the dispatcher **only after the transaction commits** — a rolled-back notification is never delivered.
- External delivery runs on the dispatcher's bounded worker pool, never on the event-consumer thread.
- Each channel gets bounded retries with exponential backoff + jitter, per-channel connect/request timeouts, and `Retry-After` handling on HTTP 429.
- Retryable failures: network errors, timeouts, HTTP 5xx, HTTP 429. Non-retryable (immediate `FAILED`): HTTP 4xx (invalid/revoked webhook, malformed payload).
- The `console` channel is always enabled (development/fallback). The `slack` channel is enabled only when `SLACK_WEBHOOK_URL` is set.
- On startup, stale `PENDING` deliveries (older than `NOTIFICATION_STALE_REDRIVE_MS`, within the retry budget) are re-driven for crash recovery.

---

# Behavioral Notes

- Rule evaluation executes **asynchronously** in a background consumer after `POST /events` returns.
- Rule lookup uses the in-memory **Rule Cache**, eliminating database reads from the evaluation hot path.
- Threshold evaluation uses **Hybrid Event Counting**:
  - Minute-level aggregated buckets (`event_counts`) for complete minutes.
  - Exact `COUNT(*)` for the active boundary minute after alert resolution.
- Event ingestion is **idempotent** using `eventId` and PostgreSQL's unique constraint.
- Only one **OPEN** alert may exist per rule (database-enforced alert idempotency).
- Rule updates are partial; only supplied fields are modified.
- Rule deletion is implemented as **soft deletion** (`is_active = false`).
- Notifications are persisted to PostgreSQL and delivered asynchronously through enabled channels (console always; Slack when configured). Delivery status is persisted per channel; external delivery never blocks the event consumer.

---

# Current Status / Addendum (2026-08-10)

- The delivery behavior described in the **Notification Endpoints** section reflects the completed **Multi-Channel Notification Delivery** milestone.
- `GET /notifications` returns `deliveries[]` per notification; the OpenAPI specification (`openapi.yaml`) documents the `Notification` and `NotificationDelivery` objects.
- Delivery status is persisted as `PENDING / SENT / FAILED` with attempt counts and errors; stale `PENDING` rows are re-driven on startup.
- Verified: 25 automated JUnit 5 tests pass, `./gradlew build` passes, the frontend build passes, E2E verification with a real backend + fake Slack webhook succeeded, and delivery to the real Slack Incoming Webhook was verified (`slack=SENT`).
- Current limitation: Slack webhook delivery is at-least-once and can theoretically duplicate if the response is lost.
- **ntfy** is planned as a second channel but is not implemented (the channel value remains `"console" | "slack"`).