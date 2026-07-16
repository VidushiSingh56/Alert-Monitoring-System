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

Reading active rules from PostgreSQL for every event would introduce unnecessary database reads on the critical request path.

## Decision

Maintain an in-memory cache of active rules indexed by event type.

The cache is updated whenever rules are created, modified, activated, or deleted.

## Alternatives Considered

- Query PostgreSQL during every evaluation.
- External cache (Redis).

## Consequences

- Eliminates database reads from the hot path.
- Faster rule lookup.
- Introduces cache synchronization logic.

---

# 6. Why Hybrid Event Counting

## Status

Accepted

## Context

The original implementation evaluated thresholds by executing a `COUNT(*)` query over raw events within the configured sliding window.

Load testing showed that repeated range-count queries became the primary scalability bottleneck.

Minute-level aggregation (`event_counts`) greatly improved performance but introduced incorrect counts immediately after alert resolution because partial-minute events before the resolution boundary were still included.

## Decision

Adopt a hybrid counting strategy.

- Complete minutes use pre-aggregated buckets.
- The active boundary minute uses an exact `COUNT(*)` query.

## Alternatives Considered

- Full raw-event scans.
- Bucket-only aggregation.
- Stream-processing framework.

## Consequences

- Preserves correctness around alert resolution.
- Eliminates expensive full-window scans.
- Evaluation cost scales with configured window size rather than raw event volume.
- Requires maintaining aggregated buckets during ingestion.

---

# 7. Why Synchronous Rule Evaluation

## Status

Accepted (Temporary MVP Decision)

## Context

The MVP prioritizes simplicity and deterministic request processing.

## Decision

Evaluate rules synchronously immediately after event ingestion.

## Alternatives Considered

- Kafka
- RabbitMQ
- Background workers

## Consequences

Advantages:

- Simple request flow.
- Easy debugging.
- No eventual consistency.

Disadvantages:

- Client waits for evaluation.
- Limited burst handling.
- Throughput tied to evaluation latency.

This decision is expected to change in a future architecture revision.

---

# 8. Why Database-Enforced Idempotency

## Status

Accepted

## Context

Distributed systems commonly use at-least-once delivery.

Network failures or client retries can cause duplicate event deliveries.

Without idempotency:

- duplicate events inflate counts
- duplicate alerts are created
- duplicate notifications are generated

## Decision

Each logical event carries a client-generated UUID (`eventId`).

The database enforces uniqueness using:

```
UNIQUE(events.event_id)
```

Event persistence uses PostgreSQL's atomic:

```sql
INSERT ... ON CONFLICT DO NOTHING
```

Duplicate deliveries are acknowledged successfully but skip:

- event persistence
- bucket updates
- rule evaluation
- alert generation
- notification creation

## Alternatives Considered

- SELECT then INSERT
- Distributed locking
- External idempotency store

## Consequences

- Exactly-once processing for logical business events.
- Eliminates race conditions.
- Single database round-trip.
- Simplifies application logic.

---

# 9. Why Atomic INSERT ... ON CONFLICT

## Status

Accepted

## Context

A duplicate check implemented as:

```
SELECT

↓

INSERT
```

can fail under concurrent requests because two clients may both observe that the event does not yet exist.

## Decision

Use PostgreSQL's atomic:

```sql
INSERT ... ON CONFLICT DO NOTHING
```

instead of separate existence checks.

## Alternatives Considered

- SELECT followed by INSERT
- Explicit database locking
- Application synchronization

## Consequences

- Atomic duplicate detection.
- Race-condition free.
- Lower database latency.
- Simpler implementation.

---

# 10. Why Alert Idempotency

## Status

Accepted

## Context

Repeated threshold evaluations should not create multiple OPEN alerts for the same rule.

## Decision

Enforce a partial unique index allowing only one OPEN alert per rule.

## Alternatives Considered

- Application-side checks.
- Periodic deduplication jobs.

## Consequences

- Prevents duplicate OPEN alerts.
- Database guarantees consistency.
- Simplifies alert creation logic.

---

# Future Decisions

The following architectural decisions are expected in future milestones:

- Kafka-based asynchronous ingestion.
- Event retention and partitioning.
- Authentication and authorization.
- Distributed deployment.
- Observability platform.
- Notification delivery architecture.