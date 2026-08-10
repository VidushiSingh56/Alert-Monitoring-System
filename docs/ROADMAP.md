# Roadmap — Real-Time Event-Driven Alert Monitoring Platform

This roadmap describes the evolution of the Alert Monitoring System from a synchronous MVP into a production-grade event-driven alerting platform. Each milestone builds upon the previous one while preserving correctness, scalability, and maintainability.

---

# Milestone 1 — Optimize Rule Evaluation ✅

## Objective

Improve the performance and correctness of the synchronous evaluation pipeline while keeping the overall architecture simple.

## Why it mattered

Initial implementations evaluated rules by repeatedly querying raw events, making rule evaluation the primary bottleneck during load testing.

## Completed Work

- Implemented in-memory rule cache indexed by event type.
- Introduced hybrid event counting using:
  - minute-level aggregated buckets (`event_counts`)
  - exact `COUNT(*)` for the active boundary minute.
- Fixed resolve-boundary correctness after alert resolution.
- Added cache diagnostics endpoint.
- Updated architecture and benchmark documentation.

## Learning Outcomes

- Cache design
- Sliding-window algorithms
- Hybrid aggregation
- Performance optimization
- Cache consistency

## Resume Impact

Demonstrates optimization of a latency-critical path using caching and aggregation while preserving correctness.

**Status:** ✅ Completed

---

# Milestone 2 — Improve Correctness & Reliability ✅

## Objective

Guarantee exactly-once processing for logical business events despite retries and duplicate deliveries.

## Why it mattered

Distributed systems commonly operate with at-least-once delivery.

Duplicate event deliveries must never inflate counts or generate duplicate alerts.

## Completed Work

- Introduced client-generated `eventId` (UUID).
- Added unique constraint on `events.event_id`.
- Implemented atomic:

```sql
INSERT ... ON CONFLICT DO NOTHING
```

- Prevented duplicate:
  - event persistence
  - bucket updates
  - rule evaluation
  - alert generation
  - notification generation
- Extended simulator with duplicate-delivery support.
- Validated idempotency through load testing.

## Learning Outcomes

- Idempotency
- Exactly-once processing
- Transaction boundaries
- Atomic SQL operations
- Distributed systems reliability

## Resume Impact

Demonstrates implementation of fault-tolerant event ingestion.

**Status:** ✅ Completed

---

# Milestone 3A — Asynchronous Event Processing ✅

## Objective

Decouple HTTP request handling from downstream rule evaluation while preserving the existing business logic.

## Why it mattered

The synchronous architecture coupled client latency to rule evaluation, reducing throughput under sustained load and preventing independent scaling of ingestion and processing.

## Completed Work

- Introduced `EventPublisher` abstraction.
- Implemented `InMemoryEventPublisher` using `LinkedBlockingQueue`.
- Added background `EventConsumer`.
- Moved rule evaluation to the consumer.
- Moved alert generation to the consumer.
- Moved notification persistence to the consumer.
- Preserved database-backed event idempotency.
- Preserved synchronous event persistence.
- Benchmarked synchronous vs asynchronous implementations.
- Updated project documentation.

## Learning Outcomes

- Producer-consumer architecture
- Asynchronous processing
- Queue-based systems
- Eventual consistency
- Background workers
- Concurrency fundamentals

## Resume Impact

Demonstrates migration from synchronous request processing to an asynchronous event-driven architecture.

**Status:** ✅ Completed

---

# Milestone 3B — Durable Messaging with Kafka 🚧

## Objective

Replace the in-memory queue with Kafka to introduce durable messaging and horizontally scalable event processing.

## Why it matters

The current implementation proves the asynchronous architecture but is limited to a single JVM because the queue exists only in memory.

Kafka introduces durability, replay capability, and distributed processing.

## Planned Work

- Replace `LinkedBlockingQueue` with Kafka.
- Implement Kafka producers.
- Implement Kafka consumers.
- Configure consumer groups.
- Design partition strategy.
- Handle consumer failures.
- Evaluate transactional producer vs Outbox Pattern.
- Benchmark Kafka against the in-memory implementation.

## Learning Outcomes

- Kafka architecture
- Distributed messaging
- Consumer groups
- Partitioning
- Offset management
- Fault tolerance

## Resume Impact

Transforms the project into a production-style event-driven platform.

**Status:** 🚧 Next Milestone

---

# Milestone 4 — Multi-Channel Notification Delivery 🚧

## Objective

Replace console-only logging with real notification delivery to external channels while keeping the alerting logic decoupled from delivery concerns.

## Completed Work

- Introduced the `NotificationChannel` abstraction (`notification.channel` package):
  - `NotificationChannel` interface + normalized `NotificationMessage` (channels never see domain `Alert`/`Rule` objects).
  - `ConsoleNotificationChannel` — always available development/fallback channel preserving the original console output.
  - `SlackNotificationChannel` — real delivery via Slack Incoming Webhook using the JDK `HttpClient` (no new HTTP dependency).
  - Configuration via environment variables only (`SLACK_WEBHOOK_URL` and friends); secrets are never hardcoded or logged.
- Added `NotificationDispatcher` — a dedicated bounded delivery executor so external HTTP calls never block the `EventConsumer`:
  - one delivery task per (notification, channel) on `notification-delivery-N` worker threads;
  - bounded retries with exponential backoff + jitter, per-channel connect/request timeouts, honoring `Retry-After` on 429, retryable vs non-retryable classification;
  - queue-full rejection marks the delivery failed without ever running on the caller thread.
- Persisted delivery state in a new `notification_deliveries` table (status `PENDING / SENT / FAILED`, `attempt_count`, `last_error`, timestamps).
- Transactional guarantee: the notification row and its PENDING delivery rows commit together; delivery tasks are enqueued only after commit — a rolled-back notification is never sent.
- Startup crash recovery: stale PENDING deliveries (past the re-drive threshold, within the retry budget) are re-enqueued on boot.
- Surface delivery status in the API (`GET /notifications` now returns `deliveries[]`) and in the React notification feed + bell drawer aggregate.
- Updated `openapi.yaml`, `README.md`, and `docs/API.md` to reflect the asynchronous delivery architecture.
- Added JUnit 5 test infrastructure (first automated tests in the repo):
  - `SlackNotificationChannelTest` — fake Slack endpoint via the JDK `HttpServer`;
  - `NotificationDispatcherTest` — retry/backoff, non-retryable fast-fail, queue-full rejection, non-blocking dispatch, startup re-drive;
  - `NotificationDeliveryStoreTest` + `NotificationServiceTest` — DB-backed, gated on a live local Postgres.

## Planned Work

- ntfy channel as a second provider (proves the abstraction without touching alerting logic).
- Delivery status tracking refinements and retry policies.
- Notification abstraction for additional channels (Email / Slack / Webhooks / etc.).

## Learning Outcomes

- External integrations
- Provider abstractions (sealed interfaces, normalized message models)
- Retry strategies
- Delivery guarantees (at-least-once with persisted status, startup re-drive)
- Secret handling via environment variables
- Non-blocking async delivery (dedicated worker pool decoupled from ingestion)

**Status:** 🚧 In Progress (Slack-first implementation complete)

---

# Milestone 5 — Observability & Operations

## Objective

Provide production-grade visibility into system behavior.

## Planned Work

- Structured logging
- Correlation IDs
- Prometheus metrics
- Grafana dashboards
- Distributed tracing
- Health endpoints

## Learning Outcomes

- Monitoring
- Incident debugging
- Operational readiness

**Status:** ⏳ Planned

---

# Milestone 6 — Scalability Improvements

## Objective

Increase throughput while maintaining correctness.

## Planned Work

- Multiple consumer threads
- Kafka consumer tuning
- PostgreSQL partitioning
- Event retention
- Worker concurrency
- Horizontal scaling
- Connection pool optimization

## Learning Outcomes

- Capacity planning
- Throughput optimization
- Distributed scalability

**Status:** ⏳ Planned

---

# Milestone 7 — Security & Hardening

## Objective

Prepare the platform for production deployment.

## Planned Work

- Authentication
- Authorization
- API rate limiting
- Flyway/Liquibase migrations
- Secure configuration
- Deployment hardening

## Learning Outcomes

- Secure backend design
- API protection
- Production readiness

**Status:** ⏳ Planned

---

# Milestone 8 — Distributed Platform Evolution

## Objective

Evolve the platform into independently deployable services.

## Planned Work

- Separate ingestion service
- Rule evaluation service
- Notification service
- Service contracts
- Containerization
- Independent deployment

## Learning Outcomes

- Microservices
- Service decomposition
- Deployment architecture

**Status:** ⏳ Planned

---

# Current Progress

| Milestone | Status |
|-----------|--------|
| Rule Cache & Hybrid Counting | ✅ Completed |
| Event Idempotency | ✅ Completed |
| Asynchronous Event Processing | ✅ Completed |
| Kafka Integration | 🚧 Next |
| Notification Channels | 🚧 In Progress (Slack-first complete) |
| Observability | ⏳ Planned |
| Scalability Improvements | ⏳ Planned |
| Security & Hardening | ⏳ Planned |
| Distributed Architecture | ⏳ Planned |

---

# Long-Term Vision

The project is evolving from a synchronous MVP into a production-ready event-driven monitoring platform featuring:

- Asynchronous producer-consumer architecture
- Durable Kafka-backed messaging
- Horizontally scalable event processing
- Exactly-once logical event handling
- Multi-channel notifications
- Production-grade observability
- Secure APIs
- Distributed deployment architecture

---

# Current Status Update — Milestone 4 Completed (2026-08-10)

This addendum records the completion of **Milestone 4 — Multi-Channel Notification Delivery**. It is appended without modifying any earlier content; the milestone sections above remain as they were written.

**Milestone 4 is now ✅ Completed** (previously marked "🚧 In Progress (Slack-first implementation complete)").

## Delivered

- **Real Slack Incoming Webhook integration** — deliveries POST to `SLACK_WEBHOOK_URL` using the JDK `HttpClient` (blocks payload, `ts` captured, `Retry-After` honored on 429).
- **Console fallback channel** — always-on development/fallback channel preserving the original console output.
- **`NotificationChannel` abstraction** — normalized `NotificationMessage`/`DeliveryResult`; channels never see domain `Alert`/`Rule` objects; the abstraction is extensible to future providers such as **ntfy** (planned, not implemented).
- **Asynchronous delivery** — dedicated bounded worker pool (`notification-delivery-*` threads) so external HTTP never blocks the `EventConsumer`.
- **Persisted delivery status** — `notification_deliveries` table records `PENDING / SENT / FAILED`, `attempt_count`, `last_error`, and timestamps.
- **Retry with exponential backoff + jitter** — bounded retries (`NOTIFICATION_MAX_ATTEMPTS`, backoff base/cap).
- **Per-channel HTTP timeouts** — connect and request timeouts.
- **Slack status handling** — 2xx success; 429/`Retry-After`; 5xx, network errors and timeouts retryable; 4xx non-retryable (immediate FAILED).
- **Startup recovery** — stale `PENDING` deliveries are re-driven on boot for crash recovery.
- **Transactional creation** — notification row + PENDING delivery rows commit in one transaction; dispatch happens only after commit (a rolled-back notification is never sent).
- **Frontend delivery status** — per-channel badges (✓/✗/pending, attempt count, error tooltip) and a bell-drawer aggregate.
- **API / OpenAPI** — `GET /notifications` returns `deliveries[]`; OpenAPI updated with the `Notification` / `NotificationDelivery` schemas.
- **Tests** — 25 automated JUnit 5 tests passing (Slack channel, dispatcher, DB-gated store/service).
- **Builds** — `./gradlew build` passing (all subprojects); frontend `vite build` passing.
- **E2E verification** — verified end-to-end against a real backend with a fake Slack webhook (success, 5xx-failure with retries, and startup re-drive of stale PENDING).
- **Real Slack verification** — verified against the real Slack Incoming Webhook (notifications 56/57: `slack=SENT`, attempt 1, no error, after the smoke-test fake server was stopped).

## Current limitation

- Slack webhook delivery is **at-least-once** and can theoretically duplicate a message if the HTTP response is lost (delivery state is persisted for visibility and startup re-drive).

## Planned

- **ntfy** channel as a second provider (proves the abstraction without touching alerting logic) — planned, not implemented.
- Additional delivery-status/retry refinements.