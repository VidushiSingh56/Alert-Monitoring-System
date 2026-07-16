# Alert Monitoring System — Architecture

_Last updated: 2026-07-16_

This document describes the runtime architecture of the Alert Monitoring System, its major components, request lifecycle, evaluation pipeline, and future evolution.

---

# 1. Overview

The Alert Monitoring System continuously ingests business events, evaluates configurable alerting rules, opens alerts when thresholds are exceeded, and records notifications.

The system is intentionally implemented as a synchronous Java MVP using Javalin and PostgreSQL, with in-memory caching for hot-path rule lookups and hybrid event counting for scalable threshold evaluation.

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
                   +-------------------------+
                   | Javalin Backend          |
                   |-------------------------|
                   | EventController         |
                   | RuleController          |
                   | AlertController         |
                   | NotificationController  |
                   +------------+------------+
                                |
        +-----------------------+----------------------+
        |                                              |
        ▼                                              ▼
+--------------------+                    +----------------------+
| Rule Cache         |                    | Event Service        |
| (In-Memory)        |                    |                      |
+--------------------+                    +----------+-----------+
                                                     |
                                                     ▼
                                      +---------------------------+
                                      | PostgreSQL               |
                                      |---------------------------|
                                      | events                   |
                                      | event_counts             |
                                      | rules                    |
                                      | alerts                   |
                                      | notifications            |
                                      +---------------------------+
```

---

# 3. Core Components

## Backend

- Event ingestion API
- Rule management
- Alert lifecycle management
- Notification persistence
- Dashboard metrics

---

## Rule Cache

The backend maintains an in-memory cache of active rules indexed by event type.

This removes database reads from the hot evaluation path.

Cache updates occur whenever rules are created, updated, activated, or deleted.

---

## Event Service

Responsible for:

- Event ingestion
- Idempotency enforcement
- Event persistence
- Updating minute buckets
- Returning the persisted event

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

- rate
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
 ┌─┴──────────────┐
 │                │
Yes              No
 │                │
 │          Persist Event
 │                │
 │          Update event_counts
 │                │
 │          RuleEngine.evaluate()
 │                │
 │         Threshold exceeded?
 │                │
 │                ▼
 │          Create Alert
 │                │
 │                ▼
 │       Create Notification
 │
 ▼
Return existing event
```

Only newly ingested events participate in rule evaluation.

Duplicate deliveries are acknowledged but do not modify system state.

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

# 7. Event Ingestion Guarantees

The system provides exactly-once processing semantics for logical business events.

Each event carries a client-generated UUID (`eventId`).

PostgreSQL enforces uniqueness using:

```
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
Lookup Rules (Rule Cache)
      │
      ▼
Hybrid Event Counting
      │
      ▼
Alert Generation
      │
      ▼
Notification Persistence
      │
      ▼
HTTP Response
```

---

# 9. Current Scalability Characteristics

Current implementation characteristics:

- Synchronous request processing
- Database-backed persistence
- In-memory rule cache
- Minute-level aggregated event counts
- Database-enforced idempotency

Current bottlenecks:

- Rule evaluation occurs inline with event ingestion.
- Throughput is constrained by synchronous processing.
- Database connection pool sizing impacts concurrency under sustained load.

---

# 10. Future Architecture

The next planned evolution replaces synchronous evaluation with an asynchronous event pipeline.

```text
              Producer

                 │

                 ▼

        POST /events

                 │

                 ▼

             Kafka Topic

                 │

        Consumer Group

                 ▼

          Rule Evaluation

                 ▼

          Alert Generation

                 ▼

         Notification Service
```

Benefits:

- Immediate acknowledgement of ingestion
- Burst absorption
- Durable event buffering
- Independent scaling of ingestion and processing
- Reduced client-facing latency

---

# 11. Summary

The current architecture emphasizes:

- Simple synchronous request handling
- In-memory cached rule lookup
- Hybrid event counting for scalable threshold evaluation
- Database-enforced idempotency
- PostgreSQL as the system of record
- Clean separation between ingestion, evaluation, and alert management

The next architectural milestone is asynchronous ingestion through Kafka, enabling higher throughput and better resilience while preserving the existing rule evaluation model.