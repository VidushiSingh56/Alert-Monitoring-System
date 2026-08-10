# Alert Monitoring System — Architecture

_Last updated: 2026-07-18_

This document describes the runtime architecture of the Alert Monitoring System, its major components, request lifecycle, asynchronous processing pipeline, and future evolution.

---

# 1. Overview

The Alert Monitoring System continuously ingests business events, evaluates configurable alerting rules, opens alerts when thresholds are exceeded, and records notifications.

The current implementation uses asynchronous event processing. Incoming events are persisted synchronously for durability and idempotency before being published to an in-memory queue. A dedicated background consumer evaluates rules, generates alerts, and records notifications independently of the HTTP request lifecycle.

The system is implemented using Java, Javalin, PostgreSQL, in-memory caching for hot-path rule lookups, minute-level event aggregation, and a BlockingQueue-based producer-consumer pipeline.

---

# 2. High-Level Architecture

```text
                    +----------------------+
                    | Event Simulator      |
                    | (Java Load Generator)|
                    +----------+-----------+
                               |
                               | HTTP POST /events
                               |
                               ▼
                 +---------------------------+
                 | Javalin Backend           |
                 +-------------+-------------+
                               |
                               ▼
                      EventController
                               |
                               ▼
                    EventService.ingest()
                               |
          +--------------------+--------------------+
          |                                         |
          ▼                                         ▼
    PostgreSQL                            EventPublisher
                                                 |
                                                 ▼
                                         BlockingQueue
                                                 |
                                                 ▼
                                          EventConsumer
                                                 |
                                                 ▼
                                            RuleEngine
                                                 |
                                                 ▼
                                            AlertService
                                                 |
                                                 ▼
                                       NotificationService
```

---

# 3. Core Components

## Backend

Responsible for:

- Event ingestion API
- Rule management
- Alert lifecycle management
- Notification persistence
- Dashboard metrics

---

## Rule Cache

The backend maintains an in-memory cache of active rules indexed by event type.

This removes database reads from the rule selection hot path.

The cache is refreshed whenever rules are created, updated, activated, or deleted.

---

## Event Service

Responsible for:

- Event ingestion
- Idempotency enforcement
- Event persistence
- Updating minute-level aggregation buckets
- Returning the persisted event

---

## Event Publisher

Provides asynchronous handoff between ingestion and processing.

Responsibilities:

- publish newly persisted events
- decouple HTTP requests from rule evaluation
- isolate producers from consumers

Current implementation uses an in-memory `LinkedBlockingQueue`.

---

## Event Consumer

Runs continuously in a dedicated background thread.

Responsibilities:

- consume queued events
- invoke the rule engine
- trigger alert generation
- trigger notification persistence

---

## Rule Engine

Responsible for:

- Selecting matching rules
- Computing event counts
- Opening alerts
- Creating notifications

---

## Load Simulator

A standalone Java application that mimics upstream microservices.

Supports configurable:

- event rate
- thread count
- duplicate deliveries
- retries
- exponential backoff
- event mix

---

# 4. Database Schema

```text
EVENTS
------
id (PK)
event_id (UUID UNIQUE)
service
event_type
reason
event_status
created_at


EVENT_COUNTS
------------
event_type
bucket
count


RULES
-----
id
event_type
threshold
window_minutes
is_active


ALERTS
------
id
rule_id
status
opened_at
acknowledged_at
resolved_at


NOTIFICATIONS
-------------
id
alert_id
message
created_at
```

---

# 5. Event Lifecycle

Every logical business event follows the pipeline below.

```text
Client
   │
   ▼
POST /events
   │
   ▼
EventController
   │
   ▼
EventService.ingest()
   │
   ▼
Duplicate eventId?
   │
 ┌─┴─────────────┐
 │               │
Yes             No
 │               │
 │        Persist Event
 │               │
 │       Update event_counts
 │               │
 │       Publish Event
 │               │
 │       Return Response
 │
 ▼

==================================
 Background Processing
==================================

BlockingQueue
      │
      ▼
EventConsumer
      │
      ▼
RuleEngine.evaluate()
      │
      ▼
Threshold exceeded?
      │
      ▼
Create Alert
      │
      ▼
Create Notification
```

Only newly ingested events participate in rule evaluation.

Duplicate deliveries are acknowledged successfully but do not modify system state.

---

# 6. Rule Evaluation

The evaluation engine combines three optimizations.

## Rule Cache

Matching rules are resolved directly from memory.

No database lookup occurs for rule selection.

---

## Hybrid Event Counting

Threshold evaluation uses a hybrid strategy.

For complete minutes:

- read pre-aggregated counts from `event_counts`

For the active boundary minute:

- execute an exact `COUNT(*)` over raw events

This preserves correctness after alert resolution while avoiding expensive full-window scans.

---

## Alert Idempotency

Each rule can have only one OPEN alert.

A partial unique index guarantees duplicate alerts cannot be created.

---

## Asynchronous Processing

Rule evaluation executes in a dedicated background consumer rather than on the HTTP request thread.

This decouples event ingestion from downstream processing and reduces request latency under sustained load.

---

# 7. Event Ingestion Guarantees

The system provides exactly-once processing semantics for logical business events.

Each event carries a client-generated UUID (`eventId`).

PostgreSQL enforces uniqueness using:

```sql
UNIQUE(event_id)
```

Persistence uses:

```sql
INSERT ... ON CONFLICT DO NOTHING
```

Duplicate deliveries:

- are acknowledged successfully
- are not persisted
- do not update minute buckets
- are not published to the queue
- do not trigger rule evaluation
- do not create alerts
- do not create notifications

---

# 8. Request Hot Path

The latency-critical request path is:

```text
POST /events
      │
      ▼
Idempotency Check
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
```

Rule evaluation, alert generation, and notification persistence execute asynchronously after the response has been returned.

---

# 9. Background Processing Pipeline

The background worker continuously processes queued events.

```text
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

Benefits:

- decouples ingestion from processing
- keeps HTTP request handling lightweight
- enables independent processing
- establishes a producer-consumer architecture
- prepares the system for Kafka

---

# 10. Current Scalability Characteristics

Current implementation characteristics:

- Asynchronous event processing
- In-memory producer-consumer queue
- Background rule evaluation
- Database-backed persistence
- In-memory rule cache
- Minute-level aggregated event counts
- Database-enforced idempotency

Observed characteristics:

- HTTP requests complete after persistence and queue publication.
- Rule evaluation executes independently of request handling.
- Event persistence and aggregation remain the dominant synchronous operations during ingestion.
- Asynchronous processing improves throughput under higher concurrency while keeping the request path independent of downstream processing.

Current limitations:

- Queue exists only in memory.
- Single consumer thread.
- Events are not durable after publication.
- Processing cannot scale across multiple application instances.

---

# 11. Future Architecture

The next planned evolution replaces the in-memory queue with Kafka.

```text
HTTP Request
      │
      ▼
Persist Event
      │
      ▼
Kafka Topic
      │
      ▼
Consumer Group
      │
      ▼
Rule Evaluation
      │
      ▼
Alert Generation
      │
      ▼
Notification Service
```

Benefits:

- durable event buffering
- horizontal scalability
- replay capability
- fault tolerance
- multiple consumer instances
- independent scaling of ingestion and processing

---

# 12. Summary

The current architecture emphasizes:

- asynchronous producer-consumer event processing
- immediate acknowledgement after successful persistence
- in-memory cached rule lookup
- hybrid event counting
- background rule evaluation
- database-enforced idempotency
- PostgreSQL as the system of record
- clean separation between ingestion and processing

The next architectural milestone replaces the in-memory queue with Kafka, enabling durable messaging and horizontally scalable event processing while preserving the existing rule evaluation model.

---

# 13. Notification Delivery Subsystem (Addendum 2026-08-10)

This section describes the notification delivery subsystem added by the **Multi-Channel Notification Delivery** milestone. It is appended without altering any earlier diagram or description.

## Components

| Component | Responsibility |
|-----------|----------------|
| `NotificationService` | Creates the notification row and one `PENDING` delivery row per enabled channel in a single transaction; enqueues delivery tasks only after the transaction commits. |
| `NotificationDispatcher` | Bounded delivery worker pool (`notification-delivery-*` threads) executing one task per (notification, channel); never blocks the `EventConsumer`. |
| `NotificationChannel` | Channel abstraction (`id`, `isConfigured`, `send`, `close`). Channels receive a normalized `NotificationMessage`, never domain `Alert`/`Rule` objects. |
| `ConsoleNotificationChannel` | Always-on development/fallback channel preserving the original console output. |
| `SlackNotificationChannel` | Real delivery via the Slack Incoming Webhook using the JDK `HttpClient` (no new HTTP dependency). |
| `NotificationDeliveryStore` | DAO over `notification_deliveries` (status `PENDING / SENT / FAILED`, attempt counts, errors, timestamps). |

## Delivery pipeline

```text
NotificationService
      |  (one transaction: notification + PENDING delivery rows)
      v
Commit
      |
      v
NotificationDispatcher (bounded worker pool, notification-delivery-* threads)
      |
      |-- NotificationChannel[console] -> log (dev/fallback, always on)
      |-- NotificationChannel[slack]   -> Slack Incoming Webhook (if SLACK_WEBHOOK_URL set)
      |
      v
notification_deliveries  (PENDING -> SENT / FAILED, attempts, errors)
```

## Delivery guarantees

- **Asynchronous** — external HTTP runs only on the dispatcher pool; the event consumer never blocks on network calls.
- **Transactional** — the notification row and its PENDING delivery rows commit together; tasks are enqueued only after commit, so a rolled-back notification is never sent.
- **Bounded retries** — exponential backoff with jitter, backoff cap, and per-channel connect/request timeouts.
- **Status classification** — 2xx success; 429 honors `Retry-After` (retryable); 5xx / network errors / timeouts retryable; 4xx non-retryable (immediate `FAILED`).
- **Crash recovery** — stale `PENDING` deliveries past `NOTIFICATION_STALE_REDRIVE_MS` (within the retry budget) are re-driven on startup.
- **At-least-once** — if the HTTP response is lost, a message could theoretically be duplicated; delivery state is persisted for visibility and startup re-drive.

## Extensibility

The `NotificationChannel` abstraction is designed to support additional providers (e.g. **ntfy**) without modifying alerting logic; ntfy is planned but not implemented.