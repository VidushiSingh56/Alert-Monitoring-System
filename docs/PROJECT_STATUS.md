# Alert Monitoring — Project Status

_Last updated: 2026-07-18_

A mini "Datadog-style" alerting system that ingests business events, evaluates configurable rules, opens alerts when an event type exceeds a threshold within a time window, and tracks the alert lifecycle.

The system now uses an asynchronous producer-consumer architecture, separating event ingestion from rule evaluation while preserving database-backed durability and exactly-once event processing.

---

## 1. Current state — what's built ✅

### Backend (Java + Javalin + PostgreSQL) — `:7070`

- **Asynchronous event ingestion** — `POST /events` persists events, updates aggregation buckets, publishes events to an in-memory queue, and returns immediately. Rule evaluation executes in a background consumer.
- **Producer-consumer architecture** — introduced `EventPublisher`, `InMemoryEventPublisher`, and `EventConsumer` to decouple ingestion from downstream processing.
- **Event identity** — every logical business event carries a client-generated `eventId` (UUID), propagated end-to-end through the simulator, API, persistence layer, and database.
- **Idempotent event ingestion** — duplicate deliveries are detected using PostgreSQL's atomic `INSERT ... ON CONFLICT DO NOTHING`. Duplicate events are acknowledged but are not persisted, published to the queue, or processed further.
- **Rules CRUD** — create / list / get / update / soft-delete (`is_active` flag).
- **Rule engine** — evaluates configurable sliding-window thresholds asynchronously.
- **Alert lifecycle** — OPEN → ACKNOWLEDGED → RESOLVED (`/alerts/{id}/acknowledge`, `/resolve`).
- **Alert idempotency** — only one OPEN alert can exist per rule (partial unique index).
- **Resolve-boundary counting** — resolving an alert resets the counting boundary; only events after the resolution timestamp contribute to future alerts.
- **Notifications** — persisted per opened alert (`GET /notifications`); delivery currently logged to the console.
- **Dashboard metrics** — `GET /dashboard` (open/resolved alerts, active rules, events last hour).
- **Rule cache** — active rules cached in memory and indexed by event type.
- **Hot-path aggregation** — maintains minute-level `event_counts` buckets during ingestion.
- **Cache diagnostics** — `GET /internal/cache` exposes cache metrics.
- **Swagger UI** — `/swagger`; hand-maintained OpenAPI specification.
- Schema auto-applied on startup; environment-driven configuration (`DB_URL`, `DB_USER`, `DB_PASSWORD`); CORS enabled.
- HikariCP connection pool configured with **30** database connections after load-testing and tuning.

---

### Rule Evaluation

Hybrid event counting strategy:

- Uses pre-aggregated `event_counts` for complete minute buckets.
- Uses an exact `COUNT(*)` for the active partial minute after the alert resolution boundary.
- Executes asynchronously in a dedicated background consumer.
- Eliminates expensive full-window scans while preserving correctness around resolve boundaries.

---

### Event Processing Pipeline

```text
POST /events
      │
      ▼
Persist Event
      │
      ▼
Update event_counts
      │
      ▼
Publish Event
      │
      ▼
HTTP Response

========================

BlockingQueue
      │
      ▼
EventConsumer
      │
      ▼
RuleEngine
      │
      ▼
AlertService
      │
      ▼
NotificationService
```

---

### Frontend (React + Vite) — `:5173`

- Dashboard
- Rules
- Event Simulator
- Alerts
- Notifications
- Auto-refreshing dashboard metrics
- Snackbar for new alerts and notifications
- Rich toast notification system:
  - Multiple stacked toasts
  - Slide-in / slide-out animations
  - Auto-dismiss + manual dismiss
  - Maximum visible toast limit

---

### Load Simulator (Standalone Java)

- Mimics upstream microservices by POSTing events over HTTP.
- Supports:
  - `--rate`
  - `--threads`
  - `--declineRate`
  - `--duplicateRate`
  - `--duration`
  - `--retries`
  - `--backoffMs`
- Generates stable UUIDs (`eventId`) for logical events.
- Duplicate deliveries intentionally reuse the same UUID.
- Retry with exponential backoff.
- Reports throughput and p50 / p95 / p99 latency.

---

## 2. What's been validated 🔬

The synchronous and asynchronous implementations were benchmarked under identical workloads.

| Scenario | Sync Throughput | Async Throughput | Observation |
|----------|----------------:|-----------------:|-------------|
| Baseline (2k ev/s) | **1,643 ev/s** | **1,486 ev/s** | Comparable performance |
| Baseline + Duplicates | **1,975 ev/s** | **1,919 ev/s** | Nearly identical |
| High Throughput (8k ev/s) | **1,682 ev/s** | **1,915 ev/s** | Async performs better |
| High Throughput + Duplicates | **2,140 ev/s** | **2,467 ev/s** | Largest improvement |

---

### Key Findings

- Event persistence and aggregation now dominate the synchronous ingestion path.
- Rule evaluation is no longer part of the latency-critical request path.
- Asynchronous processing improves throughput under higher concurrency.
- Duplicate deliveries continue to satisfy exactly-once processing semantics.
- Connection pool tuning significantly improved sustained throughput.
- The producer-consumer architecture establishes a clear migration path toward Kafka.

---

## 3. Event Ingestion Guarantees

- Every logical business event is identified by a client-generated `eventId`.
- PostgreSQL enforces uniqueness using `UNIQUE(events.event_id)`.
- Duplicate events are acknowledged successfully.
- Duplicate events are not persisted.
- Duplicate events are not published to the queue.
- Duplicate events do not update aggregation buckets.
- Duplicate events do not trigger rule evaluation.
- Duplicate events do not generate alerts.
- Duplicate events do not generate notifications.
- Every logical event is processed exactly once.

---

## 4. Architecture Decisions

- Asynchronous producer-consumer architecture separates ingestion from downstream processing.
- PostgreSQL remains the system of record.
- Rule metadata is cached in memory.
- Minute-level aggregation minimizes counting overhead.
- Database-enforced idempotency guarantees exactly-once logical event processing.
- An in-memory `LinkedBlockingQueue` validates the asynchronous architecture before introducing Kafka.

---

## 5. Known Limitations / Production Gaps

### Correctness / Reliability

1. Queue exists only in memory.
2. Events published to the queue are not durable.
3. Single consumer thread limits processing scalability.
4. Event processing is eventually consistent.
5. Minute-level aggregation intentionally trades second-level precision for simplicity.
6. No retention or archival strategy for historical events.

---

### Operational

1. No authentication / authorization.
2. No API rate limiting.
3. No automated tests.
4. Schema-on-startup instead of Flyway/Liquibase.
5. Development CORS configuration.
6. Notifications are persisted but not delivered.
7. No observability stack.
8. Single-instance deployment.
9. Connection pool tuning remains workload dependent.

---

### Product Behaviour

- One OPEN alert per rule.
- No escalation.
- No cooldown.
- No auto-resolution.
- No re-notification strategy.

---

## 6. Roadmap 🗺️

### Phase 3 — Scale & Reliability

- [x] End-to-end event identity.
- [x] Database-enforced idempotent ingestion.
- [x] Duplicate delivery simulation.
- [x] Rule cache.
- [x] Hybrid event counting.
- [x] Asynchronous producer-consumer processing.
- [x] Benchmark synchronous vs asynchronous architectures.
- [ ] Replace in-memory queue with Kafka.
- [ ] Introduce multiple consumer threads.
- [ ] Add burst/spike traffic simulation.
- [ ] Benchmark Kafka-based architecture.

---

### Phase 4 — Production Hardening

- [ ] Authentication & authorization.
- [ ] API rate limiting.
- [ ] Flyway/Liquibase migrations.
- [ ] Kafka consumer groups.
- [ ] Dead-letter queues.
- [ ] Retry topics.
- [ ] Email / Slack / PagerDuty integration.
- [ ] Observability (Prometheus, tracing, structured logging).
- [ ] Event retention & partitioning.
- [ ] Alert escalation and auto-resolution.

---

## 7. Out of Scope (Current)

- Multi-region deployment.
- High availability / clustering.
- Distributed stream processing.
- Authentication (until Phase 4).

## 7. How to run

See `README.md`.

Backend:

```bash
./gradlew run
```

Frontend:

```bash
cd frontend
npm run dev
```

Simulator:

```bash
./gradlew :simulator:run --args="--rate 2000 --threads 40 --declineRate 8 --duplicateRate 20 --duration 60"
```
for going inside psql -> psql -U alerting_user -d postgres -> \c alerting  -> \d table_name -> 
how to delete data -> drop table and build again for now -> 

DROP TABLE IF EXISTS notifications CASCADE;
DROP TABLE IF EXISTS alerts CASCADE;
DROP TABLE IF EXISTS event_counts CASCADE;
DROP TABLE IF EXISTS events CASCADE;
DROP TABLE IF EXISTS rules CASCADE;

\dt -> for viewing tables

---

# Current Status / Addendum — Multi-Channel Notification Delivery Completed (2026-08-10)

This addendum records the current implementation state without modifying earlier content in this document. Where earlier statements conflict with today's implementation, this addendum is authoritative.

## Current state

- **Notifications are now externally delivered.** Notifications are no longer console-only:
  - `console` channel — always on (development/fallback).
  - `slack` channel — real delivery via the Slack Incoming Webhook when `SLACK_WEBHOOK_URL` is set.
- **Automated tests now exist.** The repository previously had no automated tests; the notification-delivery milestone added the first JUnit 5 tests (25 tests, all passing):
  - `SlackNotificationChannelTest` (JDK `HttpServer` fake webhook);
  - `NotificationDispatcherTest` (retry/backoff, non-retryable fast-fail, queue-full rejection, non-blocking dispatch, startup re-drive);
  - `NotificationDeliveryStoreTest` + `NotificationServiceTest` (DB-gated on live local Postgres).
- **Persisted delivery status** — `notification_deliveries` tracks `PENDING / SENT / FAILED`, attempt counts, errors, and timestamps.
- **Verified builds** — `./gradlew build` and the frontend `vite build` both pass.
- **E2E verification** — validated with a real backend + fake Slack webhook (success, failure-with-retries, and startup re-drive of stale PENDING).
- **Real Slack verification** — validated against the real Slack Incoming Webhook (deliveries `slack=SENT` with one attempt and no error after the fake server was stopped).

## Current limitation

- Slack webhook delivery is at-least-once and can theoretically duplicate a message if the response is lost.
- **ntfy** is planned as a second channel but is not implemented.

## Notes on earlier statements

- The earlier statements "Notifications — delivery currently logged to the console", "Notifications are persisted but not delivered", and "No automated tests" reflect an earlier milestone and are superseded by the addendum above.