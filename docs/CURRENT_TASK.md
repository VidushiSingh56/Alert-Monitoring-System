# Current Task

## Objective

Implement asynchronous event processing to decouple HTTP request handling from rule evaluation.

The current implementation persists events synchronously to PostgreSQL for durability and idempotency before publishing them to an in-memory queue. A dedicated background consumer performs rule evaluation, alert generation, and notification persistence independently of the HTTP request lifecycle.

This milestone establishes a producer-consumer architecture while preserving existing business logic and prepares the system for a future Kafka-based implementation.

---

## Design Summary

Previously, event ingestion and rule evaluation executed synchronously within the same HTTP request.

```
Client
   │
POST /events
   │
Persist Event
   │
Update event_counts
   │
Rule Evaluation
   │
Create Alert
   │
Create Notification
   │
HTTP Response
```

The current architecture decouples ingestion from downstream processing.

```
Client
   │
POST /events
   │
Persist Event
   │
Update event_counts
   │
Publish Event
   │
HTTP Response
        │
        ▼
 In-Memory Queue
        │
        ▼
 Event Consumer
        │
Rule Evaluation
        │
Alert Generation
        │
Notification Persistence
```

Key design goals achieved:

- Decoupled ingestion from processing.
- Reduced request-path responsibilities.
- Established producer-consumer architecture.
- Preserved exactly-once processing using existing event idempotency.
- Kept PostgreSQL as the system of record.
- Prepared the architecture for Kafka migration.

---

## Affected Modules

### Backend

- EventController
- EventService
- EventPublisher
- InMemoryEventPublisher
- EventConsumer
- RuleEngine
- AlertService
- NotificationService

### Infrastructure

Current:

- LinkedBlockingQueue
- Background consumer thread

Future:

- Kafka
- Consumer groups
- Durable messaging

### Simulator

No functional changes were required.

Existing simulator continues to support:

- configurable event rate
- duplicate deliveries
- retries
- configurable concurrency

---

## Implementation Summary

### Completed

- Introduced `EventPublisher` abstraction.
- Implemented `InMemoryEventPublisher` using `LinkedBlockingQueue`.
- Added dedicated `EventConsumer` background worker.
- Moved rule evaluation out of the HTTP request path.
- Moved alert generation to asynchronous processing.
- Moved notification persistence to asynchronous processing.
- Preserved existing event idempotency guarantees.
- Preserved synchronous event persistence.
- Added graceful startup and shutdown of the background worker.
- Benchmarked synchronous and asynchronous implementations.
- Updated architecture documentation.

---

## Performance Validation

Benchmarking compared synchronous and asynchronous implementations using the existing simulator.

Observed characteristics:

- Under moderate load, throughput remained comparable because event persistence and aggregation remain synchronous.
- Under higher concurrency, asynchronous processing improved throughput by removing rule evaluation from the latency-critical request path.
- Duplicate handling remained correct in both implementations.
- No request failures were observed during benchmark runs.

Conclusion:

The dominant synchronous work during ingestion is currently database persistence and aggregation updates rather than rule evaluation. The asynchronous architecture nevertheless provides cleaner separation of concerns and establishes the foundation for distributed event processing.

---

## Current Limitations

- Queue is in-memory only.
- Events are not durable after publication.
- Single consumer thread.
- Consumer cannot scale across multiple application instances.
- Event processing remains eventually consistent after ingestion.

---

## Known Risks

- Eventual consistency between ingestion and alert creation.
- Queue contents are lost on process restart.
- Single consumer limits processing scalability.
- Duplicate delivery handling will need to be revisited when migrating to Kafka.

---

## Out of Scope

- Kafka deployment
- Multiple consumer groups
- Dead-letter queues
- Retry topics
- Distributed processing
- Notification delivery (Email / Slack / PagerDuty)
- Multi-region deployment

---

## Next Milestone (Kafka)

The next evolution replaces the in-memory queue with Kafka.

Planned improvements:

- Durable message persistence.
- Horizontal consumer scaling.
- Consumer groups.
- Replay capability.
- Improved fault tolerance.
- Independent scaling of ingestion and processing.

Open design questions:

- Transactional producer vs Outbox Pattern.
- Kafka partition strategy.
- Consumer retry policy.
- Offset commit strategy.
- Dead-letter queue design.

---

## Progress Tracker

| Date | Update | Status |
|------|--------|--------|
| 2026-07-13 | Initial synchronous alerting system completed | ✅ |
| 2026-07-14 | Rule cache introduced | ✅ |
| 2026-07-14 | Hybrid event counting implemented | ✅ |
| 2026-07-15 | Resolve-boundary correctness fix | ✅ |
| 2026-07-16 | Event identity (`eventId`) implemented | ✅ |
| 2026-07-16 | Database-enforced event idempotency completed | ✅ |
| 2026-07-16 | Duplicate simulator support completed | ✅ |
| 2026-07-17 | Introduced asynchronous producer-consumer architecture using `LinkedBlockingQueue` | ✅ |
| 2026-07-17 | Implemented background `EventConsumer` for rule evaluation | ✅ |
| 2026-07-17 | Benchmarked synchronous vs asynchronous implementations | ✅ |
| Next | Replace in-memory queue with Kafka | ⏳ |

---

# Current Status / Addendum (2026-08-10)

This document describes the **Asynchronous Event Processing** milestone, which is complete. It is preserved for history; the addendum below records later work.

- The **Multi-Channel Notification Delivery** milestone has since been completed: notifications are delivered to real Slack (Incoming Webhook) with a console fallback, delivery status is persisted, and delivery runs asynchronously on a dedicated bounded worker pool.
- The earlier "Out of Scope" list mentioned "Notification delivery (Email / Slack / PagerDuty)". Slack-first delivery is now implemented; ntfy is planned as the next channel; Email / PagerDuty remain out of scope.
- The repository now includes automated tests (25 JUnit 5 tests, passing) and both `./gradlew build` and the frontend `vite build` pass.
- The next milestone remains Kafka-backed durable messaging.