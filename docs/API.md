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
- Event ingestion is **currently synchronous**. Newly ingested events are evaluated before the HTTP request completes.
- Event ingestion is **idempotent**. Duplicate deliveries identified by `eventId` are acknowledged successfully but skipped before rule evaluation.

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
| POST | `/events` | Ingest a business event. New events are persisted and synchronously evaluated. Duplicate deliveries (same `eventId`) are acknowledged but skipped. | `service` (optional), `eventType` (required), `reason` (optional), `eventId` (optional UUID) | `201 Created` for new events, `200 OK` for duplicate deliveries | `eventType` required | `400` | `EventController`, `EventService`, `RuleEngine` |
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
  - Trigger synchronous rule evaluation.
  - Generate alerts and notifications if thresholds are exceeded.
- If the event is a duplicate:
  - Return the existing event.
  - Skip persistence.
  - Skip bucket updates.
  - Skip rule evaluation.
  - Skip alert generation.
  - Skip notification generation.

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
| GET | `/notifications` | List notifications | Optional `limit` | Notification list | `limit` integer | None | `NotificationController`, `NotificationService` |

## Notification Object

```text
id
alertId
message
createdAt
```

---

# Behavioral Notes

- Rule evaluation currently executes **synchronously** within the `POST /events` request.
- Rule lookup uses the in-memory **Rule Cache**, eliminating database reads from the evaluation hot path.
- Threshold evaluation uses **Hybrid Event Counting**:
  - Minute-level aggregated buckets (`event_counts`) for complete minutes.
  - Exact `COUNT(*)` for the active boundary minute after alert resolution.
- Event ingestion is **idempotent** using `eventId` and PostgreSQL's unique constraint.
- Only one **OPEN** alert may exist per rule (database-enforced alert idempotency).
- Rule updates are partial; only supplied fields are modified.
- Rule deletion is implemented as **soft deletion** (`is_active = false`).
- Notifications are persisted to PostgreSQL and currently logged to the console; external delivery channels are planned for a future milestone.