# Alert Monitoring System Architecture

## Overview

The Alert Monitoring System is a lightweight, event-driven alerting service that ingests business events, evaluates configurable rules, and produces alerts and notifications when thresholds are exceeded. The current implementation is an MVP designed for local development and demonstration, with a synchronous request path and an in-memory rule cache for fast evaluation.

The system is composed of:

- a Java backend built with Javalin
- a React/Vite frontend dashboard and simulator
- a PostgreSQL database as the source of truth
- a small in-memory rule cache to optimize hot-path read access

## 1. High-level architecture overview

```mermaid
flowchart LR
    User[User / Operator] --> Frontend[React Frontend]
    Frontend --> API[Javalin API]
    API --> DB[(PostgreSQL)]
    API --> Cache[In-memory Rule Cache]
    API --> AlertStore[Alerts / Notifications]
```

### Architectural characteristics

- Single-service architecture for the MVP
- Synchronous ingestion and evaluation
- Database-backed persistence for rules, events, alerts, and notifications
- In-memory indexing for active rules to avoid repeated database reads during event evaluation
- No message queue, no authentication, and no asynchronous worker pool in the current design

## 2. Component responsibilities

### Backend components

- App: bootstraps the server, wires dependencies, registers routes, and starts the HTTP server on port 7070.
- RuleService: creates, updates, lists, queries, and soft-deletes rules; also manages the write-through rule cache.
- RuleCache: stores active rules in memory and exposes an event-type index for lock-free hot-path reads.
- EventService: ingests events, persists them, updates per-minute tally buckets, and supports event counting.
- RuleEngine: evaluates incoming events against matching rules and opens alerts when thresholds are crossed.
- AlertService: creates alerts, tracks their lifecycle (OPEN, ACK, RESOLVED), and computes alert boundaries for evaluation.
- NotificationService: persists notification records and emits delivery logs for each opened alert.
- DashboardService: computes aggregate metrics for the dashboard.

### Frontend components

- Dashboard page: displays summary metrics and cache health data.
- Rules page: allows management of alert rules.
- Event Simulator page: submits test events to exercise the evaluation path.
- Alerts page: views and transitions alerts through their lifecycle.
- Notifications page: displays recent notifications.

## 3. Package structure

```text
src/main/java/com/alerting/
├── App.java
├── alert/
│   ├── AlertController.java
│   └── AlertService.java
├── config/
│   └── Db.java
├── dashboard/
│   ├── DashboardController.java
│   └── DashboardService.java
├── evaluation/
│   └── RuleEngine.java
├── event/
│   ├── EventController.java
│   └── EventService.java
├── model/
│   ├── Alert.java
│   ├── Event.java
│   ├── Notification.java
│   └── Rule.java
├── notification/
│   ├── NotificationController.java
│   └── NotificationService.java
├── rule/
│   ├── CacheController.java
│   ├── CacheStats.java
│   ├── RuleCache.java
│   ├── RuleController.java
│   └── RuleService.java
└── resources/
    └── schema.sql
```

## 4. Request lifecycle

```mermaid
sequenceDiagram
    participant Client as Client / Frontend
    participant API as Javalin Controller
    participant Service as Service Layer
    participant DB as PostgreSQL

    Client->>API: HTTP request
    API->>Service: Delegate business logic
    Service->>DB: Read/write domain data
    DB-->>Service: Result set / commit
    Service-->>API: Domain object or status
    API-->>Client: JSON response
```

### Typical flow for rule creation

1. The frontend sends a POST request to /rules.
2. RuleController parses the payload and delegates to RuleService.
3. RuleService inserts the rule into PostgreSQL.
4. The in-memory cache is updated through a write-through path.
5. The API returns the created rule as JSON.

## 5. Event lifecycle

```mermaid
flowchart TD
    A[Client submits event] --> B[EventController]
    B --> C[EventService.ingest]
    C --> D[Persist raw event]
    C --> E[Update event_counts bucket]
    D --> F[RuleEngine.evaluate]
    E --> F
    F --> G[Open alert if threshold exceeded]
    G --> H[Create notification]
```

### Event lifecycle summary

- An event is accepted through POST /events.
- The event row is inserted into the events table.
- A per-minute tally is updated in event_counts.
- The evaluation engine runs immediately in the same request thread.
- If the rule threshold is exceeded, an alert is created and a notification is persisted.

## 6. Data flow

### Core data flow

- Rules are created and managed through the rules API.
- Events are ingested and evaluated as soon as they arrive.
- Alerts are created when rule thresholds are exceeded.
- Notifications are produced for each newly opened alert.
- The frontend reads from dashboard, alerts, notifications, and events endpoints for visualization.

### Runtime data flow at a glance

```mermaid
flowchart LR
    Rules[Rules API] --> RuleStore[(rules)]
    Events[Events API] --> EventStore[(events)]
    Events --> Buckets[(event_counts)]
    Events --> Engine[RuleEngine]
    Engine --> Alerts[(alerts)]
    Engine --> Notifications[(notifications)]
    Alerts --> UI[Frontend UI]
    Notifications --> UI
```

## 7. Database schema overview

The database is the system of record. Schema initialization happens automatically during server startup with the SQL script in resources/schema.sql.

```mermaid
erDiagram
    RULES ||--o{ ALERTS : triggers
    ALERTS ||--o{ NOTIFICATIONS : produces
    EVENTS ||--o{ EVENT_COUNTS : contributes_to

    RULES {
        bigint id PK
        text name
        text event_type
        int threshold
        int window_minutes
        text severity
        boolean is_active
        timestamptz created_at
    }

    EVENTS {
        bigint id PK
        text service
        text event_type
        text reason
        timestamptz created_at
        text event_status
    }

    EVENT_COUNTS {
        text event_type PK
        timestamptz bucket PK
        bigint count
    }

    ALERTS {
        bigint id PK
        bigint rule_id FK
        text severity
        text status
        text message
        timestamptz created_at
        timestamptz acknowledged_at
        timestamptz resolved_at
    }

    NOTIFICATIONS {
        bigint id PK
        bigint alert_id FK
        text message
        timestamptz created_at
    }
```

### Table responsibilities

- rules: stores alert definitions such as event type, threshold, window, severity, and active state.
- events: stores raw ingested events for auditability and debugging.
- event_counts: stores pre-aggregated per-minute counts for faster evaluation.
- alerts: stores alert lifecycle state and metadata.
- notifications: stores a notification record created for each opened alert.

## 8. Current notification flow

```mermaid
sequenceDiagram
    participant Engine as RuleEngine
    participant AlertSvc as AlertService
    participant NotifySvc as NotificationService
    participant DB as PostgreSQL

    Engine->>AlertSvc: raiseIfAbsent(rule, message)
    AlertSvc->>DB: Insert alert with OPEN status (idempotent)
    DB-->>AlertSvc: Alert row or conflict
    AlertSvc-->>Engine: Alert created or existing alert
    Engine->>NotifySvc: send(alert)
    NotifySvc->>DB: Insert notification row
    NotifySvc-->>Engine: Complete
```

### Current behavior

- Notifications are created only when a new OPEN alert is created.
- Notification delivery is currently a persistence + logging action, not an external channel integration.
- The frontend reads notifications from the API and presents them as a feed.

## 9. Current evaluation flow

```mermaid
flowchart TD
    A[Incoming event] --> B[Find matching active rules from cache]
    B --> C[Compute alert boundary for each rule]
    C --> D[Count matching events in window from event_counts]
    D --> E{Count > threshold?}
    E -- Yes --> F[Open alert]
    E -- No --> G[No action]
    F --> H[Create notification]
```

### Evaluation semantics

- The engine evaluates only rules whose event type matches the incoming event.
- It uses the in-memory rule cache as the primary lookup mechanism.
- It counts events within the configured time window using pre-aggregated minute buckets.
- An alert fires only when the count strictly exceeds the threshold.
- Once an alert is resolved, subsequent evaluations begin counting from the alert boundary, so events are effectively “spent” after triggering a threshold breach.

## 10. Hot path

The hot path is the synchronous event ingestion and evaluation path:

1. HTTP POST /events arrives.
2. EventService writes the event and updates event_counts.
3. RuleEngine reads active rules from RuleCache.
4. Event counts are computed from event_counts rather than scanning raw events.
5. An alert and optional notification are created if the threshold is crossed.

This path is optimized for low latency in the MVP by:

- avoiding database reads for active-rule lookup at evaluation time
- using immutable snapshots in the rule cache
- using per-minute aggregates instead of full-window raw-event scans

## 11. Existing scalability bottlenecks

The current architecture is intentionally simple, but several bottlenecks become visible as load grows:

- Single-instance deployment: there is no horizontal scaling coordination for stateful in-memory caches.
- Synchronous processing: each event waits for rule evaluation inline, increasing tail latency.
- Database-centric evaluation path: event counting and alert creation still depend on PostgreSQL during the critical path.
- No message queue: the system cannot decouple ingestion from evaluation or notification dispatch.
- Limited observability: there is no tracing, metrics pipeline, or distributed logging stack yet.
- No external notification channels: email, Slack, SMS, and webhooks remain future work.
- In-memory cache is not shared across instances, so cache warm-up and consistency become issues under multi-node deployment.

## 12. Current deployment architecture

The current deployment model is local-development oriented:

- Backend: Java application running as a standalone Javalin process on port 7070.
- Frontend: Vite dev server on port 5173.
- Database: PostgreSQL running locally on port 5432.
- API documentation: served from the backend via Swagger/OpenAPI.

```mermaid
flowchart TD
    Browser[Web Browser] --> Vite[Vite Frontend :5173]
    Vite --> Javalin[Javalin API :7070]
    Javalin --> PG[(PostgreSQL :5432)]
```

## 13. Future target architecture (based on AGENTS.md)

The repository guidance describes a progression toward a production-grade event-driven platform. The target architecture moves from synchronous, single-instance processing to a more scalable and observable distributed system.

```mermaid
flowchart LR
    Ingest[HTTP Ingestion] --> Bus[Event Bus / Kafka]
    Bus --> Eval[Rule Evaluation Services]
    Eval --> Notify[Notification Event Pipeline]
    Notify --> Channels[Email / Slack / WebSocket / SMS / Webhooks]
    Eval --> Store[(PostgreSQL / Redis)]
    Notify --> Observability[Prometheus / Grafana / Logs]
```

### Target architecture direction

- Introduce an event bus such as Kafka to decouple ingestion from evaluation.
- Move evaluation and notification dispatch into asynchronous worker services.
- Use Redis for caches and transient state.
- Add WebSockets for live notification delivery.
- Add observability via Prometheus, Grafana, and structured logging.
- Containerize the application with Docker and support multi-service deployment.
- Improve reliability through retries, idempotency, dead-letter handling, and better failure recovery.

## Summary

The current implementation is an effective MVP for learning and demonstration. It provides a complete end-to-end flow for event ingestion, rule evaluation, alert lifecycle management, and notification persistence. The architecture is intentionally simple, but its next evolution is clearly toward an asynchronous, observable, and horizontally scalable event-driven platform.


## date - 15 july, 12:37am
## Hybrid Event Counting

### Problem

The original implementation evaluated rules using COUNT(*) over raw events.

### Optimization

Introduced minute-level pre-aggregated `event_counts`.

### Issue

Minute buckets lost sub-minute precision, causing false alerts when alerts were resolved mid-minute.

### Solution

Hybrid counting:

- Complete minute buckets → event_counts
- Partial boundary minute → exact COUNT(*) over raw events

### Benefits

- Preserves correctness
- Maintains scalability
- Reads O(window_minutes) bucket rows + at most one minute of raw events