# API Reference

This document summarizes the implemented REST API for the alert monitoring service. It is intentionally written as an implementation-oriented reference rather than a duplicate of the OpenAPI specification.

Base URL: http://localhost:7070

## Common behavior

- The API is served by Javalin.
- JSON is returned for successful responses and error payloads.
- No authentication is currently enforced.
- CORS is enabled for local development and any origin.
- The service uses PostgreSQL as the backing store for rules, events, alerts, notifications, and counts.

## System endpoints

| Method | Endpoint | Purpose | Request | Response | Validation | Possible errors | Related services |
|---|---|---|---|---|---|---|---|
| GET | `/health` | Liveness check for the service. | No body. | `{"status":"UP"}` | None. | None expected. | `App` |
| GET | `/dashboard` | Returns summary metrics for the dashboard. | No body. | JSON object with counts such as `openAlerts`, `resolvedAlerts`, `activeRules`, and `eventsLastHour`. | None. | None expected. | `DashboardService`, `DashboardController` |
| GET | `/internal/cache` | Exposes diagnostics for the in-memory rule cache. | No body. | JSON object with `activeRules`, `eventTypes`, `cacheReads`, `cacheWrites`, `cacheRebuilds`, and `lastRebuild`. | None. | None expected. | `RuleService`, `RuleCache`, `CacheController` |

## Rule endpoints

| Method | Endpoint | Purpose | Request | Response | Validation | Possible errors | Related services |
|---|---|---|---|---|---|---|---|
| POST | `/rules` | Creates a new alert rule. | JSON body with `name`, `eventType`, `threshold`, `windowMinutes`, and `severity`. | `201 Created` with the created rule object. | All five fields are required. Missing required values return `400` with an error message. | `400` when required fields are missing. | `RuleController`, `RuleService` |
| GET | `/rules` | Lists rules. | Optional query param `includeInactive=true` to include soft-deleted rules. | JSON array of rule objects. Active rules are returned by default. | None beyond the query flag. | None expected. | `RuleController`, `RuleService` |
| GET | `/rules/{id}` | Retrieves a rule by id. | Path parameter `id`. | `200 OK` with the matching rule object, or `404` with an error if not found. | The path id must be a numeric value. | `404` if no rule exists for the id. | `RuleController`, `RuleService` |
| PUT | `/rules/{id}` | Updates a rule. | Path parameter `id` and a JSON body with any of `name`, `eventType`, `threshold`, `windowMinutes`, `severity`, or `isActive`. | `200 OK` with the updated rule object. | The id must be numeric. The implementation applies partial updates: only provided fields are changed. | `404` if the rule does not exist. | `RuleController`, `RuleService` |
| DELETE | `/rules/{id}` | Soft-deletes a rule. | Path parameter `id`. | `200 OK` with a JSON payload such as `{"ruleId": 1, "status":"DELETED"}`. | The id must be numeric. | `404` if the rule does not exist. | `RuleController`, `RuleService` |

### Rule object shape

Rules are returned as JSON objects with fields such as:

- `id`
- `name`
- `eventType`
- `threshold`
- `windowMinutes`
- `severity`
- `isActive`
- `createdAt`

## Event endpoints

| Method | Endpoint | Purpose | Request | Response | Validation | Possible errors | Related services |
|---|---|---|---|---|---|---|---|
| POST | `/events` | Ingests a new event and triggers synchronous evaluation. | JSON body with optional `service`, `eventType`, and `reason`. `eventType` is required. | `201 Created` with the created event object. | `eventType` must be present and non-blank. | `400` if `eventType` is missing or blank. | `EventController`, `EventService`, `RuleEngine` |
| GET | `/events` | Lists recent events. | Optional query params `eventType` and `limit`. | JSON array of event objects. | `limit` is parsed as an integer and defaults to `100` if omitted. | None expected beyond invalid numeric input. | `EventController`, `EventService` |

### Event object shape

Events are returned as JSON objects with fields such as:

- `id`
- `service`
- `eventType`
- `reason`
- `eventStatus`
- `createdAt`

## Alert endpoints

| Method | Endpoint | Purpose | Request | Response | Validation | Possible errors | Related services |
|---|---|---|---|---|---|---|---|
| GET | `/alerts` | Lists alerts with optional filtering. | Optional query params `status` and `severity`. | JSON array of alert objects. | None beyond the query values. | None expected. | `AlertController`, `AlertService` |
| GET | `/alerts/{id}` | Retrieves a single alert by id. | Path parameter `id`. | `200 OK` with the alert object, or `404` if not found. | The path id must be numeric. | `404` if no alert exists. | `AlertController`, `AlertService` |
| PATCH | `/alerts/{id}/acknowledge` | Moves an alert from `OPEN` to `ACK`. | Path parameter `id`. | `200 OK` with the updated alert object. | The path id must be numeric. | `404` if the alert does not exist. | `AlertController`, `AlertService` |
| PATCH | `/alerts/{id}/resolve` | Moves an alert from `OPEN` or `ACK` to `RESOLVED`. | Path parameter `id`. | `200 OK` with the updated alert object. | The path id must be numeric. | `404` if the alert does not exist. | `AlertController`, `AlertService` |

### Alert object shape

Alerts are returned as JSON objects with fields such as:

- `id`
- `ruleId`
- `severity`
- `status`
- `message`
- `createdAt`
- `acknowledgedAt`
- `resolvedAt`

## Notification endpoints

| Method | Endpoint | Purpose | Request | Response | Validation | Possible errors | Related services |
|---|---|---|---|---|---|---|---|
| GET | `/notifications` | Lists recent notifications. | Optional query param `limit`. | JSON array of notification objects. | `limit` is parsed as an integer and defaults to `100` if omitted. | None expected beyond invalid numeric input. | `NotificationController`, `NotificationService` |

### Notification object shape

Notifications are returned as JSON objects with fields such as:

- `id`
- `alertId`
- `message`
- `createdAt`

## Notes on behavior

- Event ingestion triggers rule evaluation immediately in the same request flow. There is no queue or background worker in the current implementation.
- When a threshold is crossed, the system creates an alert and persists a notification record.
- Alerts are de-duplicated so that only one `OPEN` alert can exist per rule at a time.
- Rule updates are partial and only change fields that are supplied in the request body.
- Rule deletion is soft deletion; rules are marked inactive rather than removed from the database.
