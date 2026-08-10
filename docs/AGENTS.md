# AGENTS.md

# Project

This project is evolving into a production-inspired **Real-Time Event-Driven Alert Monitoring Platform**.

The goal is to demonstrate backend engineering skills expected from an SDE building scalable distributed systems.

The platform ingests high-volume business events, evaluates configurable alerting rules, generates alerts, persists notifications, and will eventually support multiple notification delivery channels.

The focus is on:

- Correctness
- Scalability
- Reliability
- Performance
- Maintainability

The project intentionally evolves through production-style milestones rather than implementing the final architecture upfront.

---

# Current Architecture

Current implementation includes:

- Java + Javalin REST API
- PostgreSQL persistence
- In-memory Rule Cache
- Hybrid Event Counting (minute buckets + boundary COUNT(*))
- Event Idempotency using UUID-based event identifiers
- Alert lifecycle management
- Standalone Java load simulator
- React dashboard

Current ingestion flow:

```
HTTP Request
      │
      ▼
Event Ingestion
      │
      ▼
Duplicate Detection
      │
      ▼
Persist Event
      │
      ▼
Update Minute Bucket
      │
      ▼
Rule Cache Lookup
      │
      ▼
Hybrid Event Counting
      │
      ▼
Alert Generation
      │
      ▼
Notification Persistence
```

---

# Tech Stack

## Backend

- Java 21
- Javalin
- PostgreSQL
- Gradle
- HikariCP
- Swagger/OpenAPI

## Frontend

- React
- Vite

## Infrastructure

Current

- Docker
- In-memory Rule Cache

Planned

- Redis
- Kafka
- Prometheus
- Grafana

---

# Project Vision

The architecture should gradually evolve toward a production-grade event-driven alerting platform similar to systems built at companies such as:

- Datadog
- Stripe
- Uber
- Amazon
- Adobe

When suggesting improvements, prioritize:

- Event-driven architecture
- Scalability
- Reliability
- Performance
- Maintainability
- Operational simplicity

Avoid unnecessary complexity unless it provides clear architectural value.

---

# Coding Principles

Always prefer:

- Clean Architecture
- SOLID principles
- Small focused classes
- Thin controllers
- Rich service layer
- Constructor dependency injection
- Clear separation of responsibilities

Avoid:

- God classes
- Duplicate logic
- Premature optimization
- Framework-heavy solutions
- Large methods

---

# Performance Principles

Always consider:

- Time complexity
- Database query complexity
- Memory usage
- Throughput
- Latency
- Lock contention
- Connection pool utilization

Whenever suggesting optimizations:

- Explain why.
- Quantify expected benefits when possible.
- Discuss tradeoffs.

Prefer improving algorithms before adding infrastructure.

---

# Reliability Principles

Whenever implementing functionality, evaluate:

- Idempotency
- Duplicate events
- Retry behavior
- Transactions
- Race conditions
- Ordering guarantees
- Failure recovery

Maintain the following guarantees unless explicitly changing them:

- Event ingestion is idempotent.
- Duplicate deliveries never create duplicate alerts.
- Duplicate deliveries never update aggregation buckets.
- Duplicate deliveries never trigger rule evaluation.
- Duplicate deliveries never create duplicate notifications.

---

# Scalability Principles

Current optimizations:

- Rule Cache eliminates database reads from the evaluation hot path.
- Hybrid Event Counting avoids full-window scans.
- Minute-level aggregation reduces evaluation complexity.

Future optimizations should prioritize:

- Queue-based asynchronous processing
- Horizontal scalability
- Reduced database contention
- Efficient aggregation
- Backpressure handling

---

# AI Behaviour

Before implementing medium or large changes:

1. Explain the problem.
2. Explain why the current implementation is insufficient.
3. Explain the proposed design.
4. Discuss tradeoffs.
5. Discuss alternatives.
6. Then implement.

When reviewing code, always explain:

- Why the change improves the design.
- Performance implications.
- Scalability implications.
- Database implications.
- Concurrency implications.
- Reliability implications.

Assume the developer wants to learn backend engineering rather than simply receive code.

---

# Existing Project Constraints

These are intentional MVP decisions.

Do not automatically replace them unless explicitly requested.

Current constraints:

- Synchronous event ingestion
- Single backend instance
- PostgreSQL as the single source of truth
- Notifications persisted but not externally delivered
- No authentication
- Limited observability
- Schema-on-startup
- No automated tests

Treat these as roadmap items rather than bugs.

---

# Future Direction

The preferred long-term architecture is:

```
HTTP Ingestion
        │
        ▼
 Message Queue
        │
        ▼
 Rule Evaluation
        │
        ▼
 Alert Events
        │
        ▼
 Notification Dispatcher
        │
        ▼
 Delivery Channels
```

Supported notification channels may eventually include:

- Email
- Slack
- SMS
- WebSocket
- Webhooks

---

# Engineering Standards

Whenever possible:

- Write production-quality code.
- Keep methods small.
- Keep APIs consistent.
- Prefer readability over cleverness.
- Add comments only where they improve understanding.
- Preserve backward compatibility unless intentionally changing behavior.
- Add tests for new business logic.
- Update documentation whenever architecture or behavior changes.

Always leave the codebase cleaner than you found it.

---

# Current Status / Addendum (2026-08-10)

This addendum records implementation status without modifying the guidance above. Some statements in this file reflect earlier milestones and are superseded by this addendum.

- **Notifications are now externally delivered.** The "Existing Project Constraints" entry "Notifications persisted but not externally delivered" is outdated: notifications are delivered to a real Slack Incoming Webhook (`SLACK_WEBHOOK_URL`) with an always-on console fallback, via a `NotificationChannel` abstraction.
- **Automated tests now exist.** The constraint "No automated tests" is outdated: the repository now has JUnit 5 tests (25 tests, passing), including DB-backed tests gated on a live local Postgres.
- Notification delivery is asynchronous on a dedicated bounded worker pool, with persisted delivery status (`PENDING / SENT / FAILED`), bounded retries with backoff/jitter, per-channel timeouts, and startup re-drive of stale `PENDING` deliveries.
- Current limitation: Slack webhook delivery is at-least-once and can theoretically duplicate a message if the response is lost. ntfy is planned as the next channel (not implemented).
- Build/verification status: `./gradlew build` passes, the frontend `vite build` passes, E2E verification with a fake Slack webhook succeeded, and real Slack delivery was verified.