# Architectural Decisions

This document records significant architectural decisions made during the implementation of the Alert Monitoring System. Each decision documents the problem, the chosen approach, alternatives considered, and the resulting trade-offs.

---

# 1. Why Javalin

## Status

Accepted

## Context

The backend is a standalone Java service exposing REST APIs for event ingestion, rule management, alerts, notifications, and dashboard metrics.

The project required a lightweight HTTP framework with minimal configuration and a fast development cycle.

## Decision

Use **Javalin** as the web framework.

## Alternatives Considered

- Spring Boot
- Java Servlets
- Micronaut

## Consequences

- Small dependency footprint.
- Fast application startup.
- Simple routing model.
- Less infrastructure compared to Spring Boot.

---

# 2. Why Gradle

## Status

Accepted

## Context

The repository contains multiple Java modules including the backend service and a standalone load simulator.

## Decision

Use **Gradle** with the Gradle Wrapper.

## Alternatives Considered

- Maven
- Manual build scripts

## Consequences

- Simple multi-module builds.
- Easy project setup.
- Consistent developer workflow.

---

# 3. Why PostgreSQL

## Status

Accepted

## Context

The application requires durable storage for:

- events
- rules
- alerts
- notifications
- aggregated event counts

## Decision

Use PostgreSQL as the system of record.

## Alternatives Considered

- Embedded databases
- File-based persistence
- NoSQL databases

## Consequences

- ACID transactions.
- Strong consistency.
- Rich SQL support.
- Native support for unique constraints used by idempotency.

---

# 4. Why Layered Architecture

## Status

Accepted

## Context

The project is intended to remain readable while separating HTTP concerns from business logic and persistence.

## Decision

Organize the application into:

- Controllers
- Services
- Models
- Configuration

## Alternatives Considered

- Single-class implementation
- Domain-driven architecture
- Framework-heavy layering

## Consequences

- Easier testing.
- Better separation of responsibilities.
- Simple navigation through the codebase.

---

# 5. Why Rule Cache

## Status

Accepted

## Context

Every incoming event may trigger rule evaluation.

Reading active rules from PostgreSQL for every event would introduce unnecessary database reads.

## Decision

Maintain an in-memory cache of active rules indexed by event type.

The cache is updated whenever rules are created, modified, activated, or deleted.

## Alternatives Considered

- Query PostgreSQL during every evaluation.
- External cache (Redis).

## Consequences

- Eliminates database reads during rule evaluation.
- Faster rule lookup.
- Introduces cache synchronization logic.

---

# 6. Why Hybrid Event Counting

## Status

Accepted

## Context

The original implementation evaluated thresholds using full `COUNT(*)` queries over raw events.

This became increasingly expensive as event volume grew.

Using only aggregated minute buckets improved performance but produced incorrect counts immediately after alert resolution because events before the resolution boundary were still included.

## Decision

Adopt a hybrid counting strategy.

- Complete minutes use pre-aggregated buckets.
- The active boundary minute uses an exact `COUNT(*)`.

## Alternatives Considered

- Full raw-event scans.
- Bucket-only aggregation.
- Stream-processing framework.

## Consequences

- Preserves correctness after alert resolution.
- Avoids expensive full-window scans.
- Evaluation cost scales with window size instead of raw event volume.
- Requires maintaining aggregated buckets during ingestion.

---

# 7. Why Asynchronous Event Processing

## Status

Accepted

## Context

Initially, rule evaluation executed synchronously during every HTTP request.

As event rates increased, request latency became coupled to downstream processing such as rule evaluation, alert generation, and notification persistence.

This architecture also prevented the system from absorbing traffic bursts efficiently.

## Decision

Introduce asynchronous event processing using a producer-consumer architecture.

Incoming events are:

1. persisted synchronously,
2. published to an in-memory queue,
3. processed asynchronously by a background consumer.

## Alternatives Considered

- Continue synchronous processing.
- Kafka.
- RabbitMQ.
- Scheduled background polling.

## Consequences

Advantages:

- Decouples ingestion from rule evaluation.
- Reduces request-path responsibilities.
- Improves throughput under higher concurrency.
- Establishes a clean producer-consumer architecture.
- Provides a straightforward migration path to Kafka.

Disadvantages:

- Introduces eventual consistency.
- Requires queue lifecycle management.
- Background processing failures require separate handling.

---

# 8. Why LinkedBlockingQueue for the MVP

## Status

Accepted

## Context

The objective of this milestone was to validate asynchronous processing without introducing distributed infrastructure.

Using Kafka immediately would significantly increase operational complexity and obscure the architectural changes being introduced.

## Decision

Implement the producer-consumer pipeline using Java's `LinkedBlockingQueue`.

## Alternatives Considered

- Apache Kafka.
- RabbitMQ.
- ActiveMQ.

## Consequences

Advantages:

- Extremely lightweight.
- No external infrastructure.
- Easy local development.
- Clearly demonstrates asynchronous architecture.

Disadvantages:

- Queue is memory-only.
- No durability.
- Single JVM only.
- Cannot scale across multiple instances.

This implementation serves as an architectural stepping stone toward Kafka.

---

# 9. Why Database-Enforced Event Idempotency

## Status

Accepted

## Context

Client retries and at-least-once delivery can produce duplicate events.

Without idempotency:

- duplicate events inflate counts
- duplicate alerts are generated
- duplicate notifications are created

## Decision

Each event carries a client-generated UUID (`eventId`).

The database enforces uniqueness using:

```sql
UNIQUE(events.event_id)
```

Persistence uses:

```sql
INSERT ... ON CONFLICT DO NOTHING
```

Duplicate events:

- are acknowledged
- are not persisted
- are not published to the queue
- do not trigger downstream processing

## Alternatives Considered

- SELECT then INSERT.
- Distributed locking.
- External idempotency service.

## Consequences

- Exactly-once processing for logical events.
- Eliminates race conditions.
- Single database round-trip.
- Simplifies application logic.

---

# 10. Why Atomic INSERT ... ON CONFLICT

## Status

Accepted

## Context

Separate existence checks introduce race conditions under concurrent requests.

## Decision

Use PostgreSQL's atomic:

```sql
INSERT ... ON CONFLICT DO NOTHING
```

## Alternatives Considered

- SELECT followed by INSERT.
- Explicit locking.
- Application synchronization.

## Consequences

- Atomic duplicate detection.
- Race-condition free.
- Lower latency.
- Simpler implementation.

---

# 11. Why Alert Idempotency

## Status

Accepted

## Context

Repeated threshold evaluations should never create multiple OPEN alerts for the same rule.

## Decision

Enforce a partial unique index allowing only one OPEN alert per rule.

## Alternatives Considered

- Application-side checks.
- Periodic deduplication.

## Consequences

- Prevents duplicate OPEN alerts.
- Database guarantees consistency.
- Simplifies alert creation logic.

---

# Future Decisions

The following architectural decisions are expected in future milestones:

- Kafka replacing the in-memory queue.
- Consumer groups and partition strategy.
- Transactional Outbox Pattern.
- Dead-letter queues and retry topics.
- Event retention strategy.
- Authentication and authorization.
- Distributed deployment.
- Observability platform.
- Notification delivery architecture.

---

# Notification Delivery — Decision Addenda (2026-08-10)

The following decisions were made during the **Multi-Channel Notification Delivery** milestone. They are appended without modifying the decisions above.

# 12. Why a Dedicated Bounded Delivery Worker Pool

## Status

Accepted

## Context

External HTTP delivery is slow and failure-prone. Running it inline would couple alert evaluation latency to third-party network behavior and block the single background `EventConsumer`.

## Decision

Introduce a dedicated `NotificationDispatcher` — a bounded `ThreadPoolExecutor` with a bounded queue (`notification-delivery-*` threads) — so external HTTP calls never run on the event-consumer thread.

## Alternatives Considered

- Deliver synchronously inside the consumer.
- A separate thread per notification (unbounded).
- A single delivery thread (serialization bottleneck).

## Consequences

Advantages:

- The event consumer never blocks on network calls.
- Bounded concurrency and backpressure (queue-full rejection marks the delivery failed rather than blocking the caller).
- Independent scaling/tuning of delivery concurrency.

Disadvantages:

- Adds a second pool/lifecycle to manage.
- Ordering across channels is not guaranteed.

---

# 13. Why a NotificationChannel Abstraction

## Status

Accepted

## Context

The system will eventually support multiple delivery providers (Slack, ntfy, email, etc.). Delivery concerns should not leak into alerting logic.

## Decision

Introduce the `NotificationChannel` interface with a normalized `NotificationMessage` and `DeliveryResult`. Channels never see domain `Alert`/`Rule` objects and are enabled purely via environment variables.

## Alternatives Considered

- Direct Slack calls inside `NotificationService`.
- A configuration-driven single-interface implementation per provider.

## Consequences

Advantages:

- New providers (e.g. ntfy) can be added without touching alerting logic.
- Normalized message model decouples channel payload formats.
- Secrets are handled per-channel via environment variables, never hardcoded or logged.

Disadvantages:

- Slightly more abstraction than a direct-call MVP.

---

# 14. Why Persisted At-Least-Once Slack Delivery

## Status

Accepted

## Context

Webhook delivery is inherently at-least-once: a lost HTTP response can cause a duplicate even when the message was delivered. The system needed a durable record of delivery attempts for visibility and recovery.

## Decision

Persist delivery state per (notification, channel) in `notification_deliveries` (`PENDING / SENT / FAILED`, attempt counts, errors, timestamps) and re-drive stale `PENDING` rows on startup.

## Alternatives Considered

- Fire-and-forget HTTP calls with no persisted state.
- Exactly-once delivery via an external message bus (Kafka) — deferred to the Kafka milestone.

## Consequences

Advantages:

- Full visibility into delivery status and failures (API + frontend).
- Crash recovery via startup re-drive.
- At-least-once duplicates are visible and diagnosable.

Disadvantages:

- Theoretically, a lost response can produce a duplicate Slack message.

---

# 15. Why Transactional Creation with Post-Commit Dispatch

## Status

Accepted

## Context

If the notification row and its delivery rows are not created atomically, a rolled-back notification could still be delivered (or a committed notification could lack delivery rows).

## Decision

Create the notification row and its `PENDING` delivery rows in a single transaction, and enqueue delivery tasks only after the transaction commits.

## Alternatives Considered

- Insert then dispatch in separate statements without a transaction.
- An outbox pattern with a polling publisher (overkill for the current single-JVM scope).

## Consequences

Advantages:

- A rolled-back notification is never sent.
- A committed notification always has delivery rows.
- Simple, correct, and testable.

Disadvantages:

- Requires careful manual transaction handling and commit-gated enqueue.

---

# 16. Why the JDK HttpClient (No New HTTP Dependency)

## Status

Accepted

## Context

The project intentionally minimizes dependencies. Adding an HTTP client library (e.g. OkHttp, Apache HttpClient) for a single webhook POST was unnecessary.

## Decision

Use the JDK `java.net.http.HttpClient` for channel HTTP calls, with per-channel connect/request timeouts.

## Alternatives Considered

- OkHttp / Apache HttpClient 5.
- Javalin's bundled HTTP client.

## Consequences

Advantages:

- Zero new dependencies.
- Sufficient for webhook POSTs with timeouts and `Retry-After` handling.
- Easy to test with the JDK `HttpServer`.

Disadvantages:

- Fewer advanced features than dedicated HTTP client libraries (not needed for current scope).