# Roadmap — Real-Time Event-Driven Alert Monitoring Platform

This roadmap describes the planned evolution of the Alert Monitoring System from a synchronous MVP into a production-grade event-driven alerting platform. Each milestone builds upon the previous one while preserving correctness, scalability, and maintainability.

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
  - exact `COUNT(*)` for the partial boundary minute.
- Fixed resolve-boundary correctness after alert resolution.
- Added cache diagnostics endpoint.
- Updated architecture and load testing documentation.

## Learning Outcomes

- Cache design
- Sliding-window algorithms
- Hybrid aggregation strategies
- Performance optimization
- Cache consistency

## Resume Impact

Demonstrates optimization of a hot request path using caching and pre-aggregation while preserving correctness.

**Status:** ✅ Completed

---

# Milestone 2 — Improve Correctness & Reliability ✅

## Objective

Guarantee exactly-once processing for logical business events despite retries and duplicate deliveries.

## Why it mattered

Distributed systems commonly operate with at-least-once delivery. Duplicate event deliveries must not inflate counts or generate duplicate alerts.

## Completed Work

- Introduced client-generated `eventId` (UUID).
- Added unique constraint on `events.event_id`.
- Implemented atomic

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
- Validated duplicate-delivery scenarios through load testing.

## Learning Outcomes

- Idempotency
- Transaction boundaries
- Exactly-once processing
- Atomic SQL operations
- Distributed systems reliability

## Resume Impact

Shows practical implementation of idempotency and fault-tolerant event ingestion.

**Status:** ✅ Completed

---

# Milestone 3 — Asynchronous Event Ingestion 🚧

## Objective

Decouple HTTP request handling from rule evaluation using a durable message queue.

## Why it matters

The current synchronous architecture couples request latency to evaluation cost and limits burst handling.

## Planned Work

- Introduce Kafka (or equivalent).
- Publish newly ingested events to the queue.
- Build background consumers.
- Move rule evaluation to consumers.
- Move notification generation to consumers.
- Preserve event idempotency.
- Return immediate acknowledgement after successful ingestion.

## Learning Outcomes

- Event-driven architecture
- Producer/consumer patterns
- Queue semantics
- Eventual consistency
- Distributed processing

## Resume Impact

Transforms the project into a true event-driven backend architecture.

**Status:** 🚧 Next Milestone

---

# Milestone 4 — Multi-Channel Notification Delivery

## Objective

Support real notification delivery channels instead of console logging.

## Planned Work

- Email notifications
- Slack integration
- Webhooks
- WebSocket support
- Delivery status tracking
- Retry policies

## Learning Outcomes

- External integrations
- Retry strategies
- Delivery guarantees
- Channel abstraction

**Status:** Planned

---

# Milestone 5 — Observability & Operations

## Objective

Provide production-grade visibility into system behavior.

## Planned Work

- Structured logging
- Correlation IDs
- Prometheus metrics
- Grafana dashboards
- Health endpoints
- Distributed tracing

## Learning Outcomes

- Monitoring
- Incident debugging
- Operational readiness

**Status:** Planned

---

# Milestone 6 — Scalability Improvements

## Objective

Increase throughput while maintaining correctness.

## Planned Work

- Queue tuning
- Consumer scaling
- Event retention
- PostgreSQL partitioning
- Worker concurrency
- Horizontal scaling

## Learning Outcomes

- Capacity planning
- Throughput optimization
- Distributed scaling

**Status:** Planned

---

# Milestone 7 — Security & Hardening

## Objective

Prepare the platform for production deployment.

## Planned Work

- Authentication
- Authorization
- Rate limiting
- Secure configuration
- Versioned database migrations
- Deployment hardening

## Learning Outcomes

- Secure backend design
- API protection
- Operational security

**Status:** Planned

---

# Milestone 8 — Distributed Platform Evolution

## Objective

Evolve the system from a single service into independently deployable components.

## Planned Work

- Separate ingestion service
- Rule evaluation service
- Notification service
- Independent deployment
- Service contracts
- Containerization

## Learning Outcomes

- Distributed systems
- Service decomposition
- Deployment architecture

**Status:** Planned

---

# Current Progress

| Milestone | Status |
|-----------|--------|
| Rule Cache & Hybrid Counting | ✅ Completed |
| Event Idempotency | ✅ Completed |
| Async Event Ingestion | 🚧 Next |
| Notification Channels | ⏳ Planned |
| Observability | ⏳ Planned |
| Scalability Improvements | ⏳ Planned |
| Security & Hardening | ⏳ Planned |
| Distributed Architecture | ⏳ Planned |

---

# Long-Term Vision

The project aims to evolve from a synchronous alerting MVP into a production-ready, event-driven monitoring platform featuring:

- Durable asynchronous event ingestion
- Horizontally scalable processing
- Exactly-once event handling
- Multi-channel notifications
- Production-grade observability
- Secure APIs
- Distributed deployment architecture