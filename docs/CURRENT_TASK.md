# Current Task

## Objective

Implement **asynchronous event ingestion** to decouple HTTP request handling from rule evaluation.

The goal is to allow the ingestion API to acknowledge events immediately while processing rule evaluation and notification generation asynchronously through a message queue.

---

## Design Summary

The current architecture performs event ingestion and rule evaluation synchronously within the same HTTP request.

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

The next iteration will decouple ingestion from processing.

```
Client
   │
POST /events
   │
Persist Event
   │
Publish Event
   │
HTTP 202 Accepted
        │
        ▼
   Message Queue
        │
        ▼
 Event Consumer
        │
Rule Evaluation
        │
Alert Generation
        │
Notification
```

Key design goals:

- Decouple ingestion from processing.
- Reduce client-facing latency.
- Absorb traffic bursts.
- Improve scalability.
- Preserve exactly-once processing using existing event idempotency.
- Keep PostgreSQL as the source of truth.

---

## Affected Modules

### Backend

- EventController
- EventService
- RuleEngine
- AlertService
- NotificationService

### Infrastructure

- Message queue (Kafka or equivalent)
- Consumer worker
- Producer abstraction

### Simulator

No functional changes expected.

Existing simulator should continue generating:

- configurable event rate
- duplicate deliveries
- retries

---

## Implementation Checklist

- [ ] Choose queue implementation (Kafka or equivalent)
- [ ] Introduce producer abstraction
- [ ] Publish newly ingested events to the queue
- [ ] Implement background consumer
- [ ] Move rule evaluation to the consumer
- [ ] Move notification generation to the consumer
- [ ] Preserve idempotent processing
- [ ] Return HTTP acknowledgement immediately after ingestion
- [ ] Benchmark synchronous vs asynchronous architectures
- [ ] Update architecture documentation

---

## Known Risks

- Eventual consistency between ingestion and alert creation.
- Queue consumer failures.
- Message ordering.
- Duplicate deliveries from the queue.
- Offset management and recovery.
- Exactly-once semantics across producer and consumer.

---

## Out of Scope

- Distributed Kafka deployment.
- Multiple consumer groups.
- Dead-letter queues.
- Retry topics.
- Notification delivery (Email / Slack / PagerDuty).
- Multi-region deployment.

---

## Open Questions

- Which queue implementation should be used for the MVP?
- Should events be persisted before publishing or after publishing?
- Should the producer be transactional?
- How should consumer failures be retried?
- What acknowledgement semantics should the API expose (200 vs 202)?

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
| 2026-07-16 | Begin asynchronous ingestion milestone | 🚧 |