# Alert Monitoring

A mini **Datadog-style Alert Monitoring System** built with **Java, Javalin, PostgreSQL, and React**.

The system ingests business events, evaluates configurable alerting rules, opens alerts when thresholds are exceeded within sliding time windows, and manages the complete alert lifecycle (**OPEN → ACKNOWLEDGED → RESOLVED**).

The current implementation uses an **asynchronous producer-consumer architecture**, where events are persisted synchronously for durability before being processed asynchronously by a background consumer.

## Features

### Backend

- Asynchronous event ingestion
- Producer-consumer event processing
- Rule CRUD operations
- Sliding-window alert evaluation
- Rule cache using immutable snapshots
- Hybrid event counting
- Database-enforced event idempotency
- Alert lifecycle management
- Multi-channel notification delivery (Slack Incoming Webhook + console fallback)
- Notification delivery status tracking (PENDING / SENT / FAILED, attempts, errors)
- Dashboard metrics
- Swagger / OpenAPI documentation

### Frontend

- Dashboard
- Rules management
- Event simulator
- Alerts
- Notifications
- Live toast notifications

### Performance

- Standalone Java load simulator
- Duplicate delivery simulation
- Retry with exponential backoff
- Throughput and latency reporting (p50 / p95 / p99)
- Synchronous vs asynchronous benchmarking

---

# Tech Stack

### Backend

- Java 17
- Javalin
- PostgreSQL
- HikariCP
- Gradle

### Frontend

- React
- Vite

### Infrastructure

- LinkedBlockingQueue (current asynchronous pipeline)
- PostgreSQL
- Dedicated notification-delivery worker pool (decoupled from the event consumer)
- Swagger / OpenAPI

---

# Prerequisites

| Tool | Version | Notes |
|------|---------|-------|
| JDK | 17+ | Backend targets Java 17 |
| Gradle | Wrapper (`./gradlew`) | No installation required |
| Node + npm | Node 20+ | Frontend |
| PostgreSQL | 14+ | Local instance |

---

# One-Time Setup

## Create PostgreSQL Database

```bash
psql -d postgres -c "CREATE ROLE alerting_user LOGIN;"
psql -d postgres -c "CREATE DATABASE alerting OWNER alerting_user;"
```

The schema is created automatically during application startup.

---

## Install Frontend Dependencies

```bash
cd frontend
npm install
```

---

# Running the Application

## Backend

```bash
./gradlew run
```

Backend:

```
http://localhost:7070
```

Swagger:

```
http://localhost:7070/swagger
```

---

## Frontend

```bash
cd frontend
npm run dev
```

Frontend:

```
http://localhost:5173
```

---

## Load Simulator

Baseline:

```bash
./gradlew :simulator:run --args="--rate 2000 --threads 20 --declineRate 70 --duration 60"
```

Duplicate delivery:

```bash
./gradlew :simulator:run --args="--rate 2000 --threads 20 --declineRate 70 --duplicateRate 20 --duration 60"
```

High throughput:

```bash
./gradlew :simulator:run --args="--rate 8000 --threads 100 --declineRate 70 --duration 60"
```

---

# Configuration

### Backend

| Variable | Default |
|----------|---------|
| DB_URL | jdbc:postgresql://localhost:5432/alerting |
| DB_USER | alerting_user |
| DB_PASSWORD | *(empty)* |

### Notification Delivery

External notification channels are enabled purely through environment variables; secrets are never hardcoded. The **console** channel is always available as a development/fallback. **Slack** is enabled only when `SLACK_WEBHOOK_URL` is set.

| Variable | Default | Purpose |
|----------|---------|---------|
| SLACK_WEBHOOK_URL | *(unset — Slack disabled)* | Slack Incoming Webhook URL (secret; never logged) |
| NOTIFICATION_DELIVERY_THREADS | 2 | Delivery worker threads |
| NOTIFICATION_DELIVERY_QUEUE | 1000 | Bounded delivery queue capacity |
| NOTIFICATION_MAX_ATTEMPTS | 3 | Max delivery attempts per channel (bounded retries) |
| NOTIFICATION_BACKOFF_BASE_MS | 1000 | Exponential backoff base |
| NOTIFICATION_BACKOFF_CAP_MS | 30000 | Backoff cap |
| NOTIFICATION_HTTP_CONNECT_TIMEOUT_MS | 5000 | Per-channel HTTP connect timeout |
| NOTIFICATION_HTTP_REQUEST_TIMEOUT_MS | 10000 | Per-channel HTTP request timeout |
| NOTIFICATION_STALE_REDRIVE_MS | 30000 | Age after which stale PENDING deliveries are re-driven on startup |
| NOTIFICATION_DASHBOARD_URL | http://localhost:5173 | Dashboard link embedded in delivered messages |

Example (PowerShell):

```powershell
$env:SLACK_WEBHOOK_URL="https://hooks.slack.com/services/T0000/B0000/XXXX"
```

### Frontend

| Variable | Default |
|----------|---------|
| VITE_API_BASE | http://localhost:7070 |

---

# API Overview

| Method | Endpoint | Purpose |
|---------|----------|---------|
| GET | `/health` | Health check |
| POST | `/rules` | Create rule |
| GET | `/rules` | List rules |
| GET | `/rules/{id}` | Get rule |
| PUT | `/rules/{id}` | Update rule |
| DELETE | `/rules/{id}` | Soft delete rule |
| POST | `/events` | Ingest event |
| GET | `/events` | List events |
| GET | `/alerts` | List alerts |
| GET | `/alerts/{id}` | Get alert |
| PATCH | `/alerts/{id}/acknowledge` | Acknowledge alert |
| PATCH | `/alerts/{id}/resolve` | Resolve alert |
| GET | `/notifications` | List notifications with per-channel delivery status |
| GET | `/dashboard` | Dashboard metrics |
| GET | `/internal/cache` | Rule cache metrics |

Interactive API:

```
http://localhost:7070/swagger
```

---

# Event Processing Pipeline

Every logical business event carries a unique **eventId (UUID)**.

```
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
NotificationService (persists notification + PENDING deliveries in one tx)
      │
      ▼
NotificationDispatcher (bounded worker pool — never blocks the EventConsumer)
      │
      ├── NotificationChannel[console] → log (dev/fallback, always on)
      ├── NotificationChannel[slack]   → Slack Incoming Webhook (if SLACK_WEBHOOK_URL set)
      │
      ▼
notification_deliveries (PENDING → SENT / FAILED, attempts, errors)
```

External delivery runs exclusively on `notification-delivery-*` threads with bounded retries
(exponential backoff + jitter), per-channel timeouts, and startup re-drive of stale PENDING rows.

Duplicate events are acknowledged immediately but are not persisted, published, or processed further.

---

# Rule Evaluation

The evaluation engine combines three optimizations.

## Rule Cache

- Active rules cached in memory.
- Immutable snapshots.
- Lock-free reads.
- Atomic cache rebuilds.

---

## Hybrid Event Counting

Threshold evaluation combines:

- minute-level aggregated buckets
- exact boundary-minute counting

This preserves correctness after alert resolution while avoiding expensive full-window scans.

---

## Alert Idempotency

A partial unique index guarantees that only one OPEN alert exists for a rule at any time.

---

# Event Idempotency

Every logical business event carries a client-generated UUID (`eventId`).

PostgreSQL enforces uniqueness using:

```sql
UNIQUE(events.event_id)
```

Persistence uses:

```sql
INSERT ... ON CONFLICT DO NOTHING
```

Duplicate events:

- are acknowledged successfully
- are not persisted
- are not published to the queue
- do not update event counts
- do not trigger rule evaluation
- do not create alerts
- do not create notifications

This provides exactly-once processing for logical business events.

---

# Project Structure

```
alertMonitoring/
│
├── src/
│   ├── App.java
│   ├── config/
│   ├── evaluation/
│   ├── event/
│   ├── rule/
│   ├── alert/
│   ├── notification/
│   ├── dashboard/
│   └── resources/
│
├── simulator/
│
├── frontend/
│
├── docs/
│
├── build.gradle
├── settings.gradle
└── gradlew
```

---

# Current Architecture

Current implementation:

- Asynchronous producer-consumer architecture
- Background event processing
- In-memory `LinkedBlockingQueue`
- Rule cache
- Hybrid event counting
- Database-enforced idempotency
- PostgreSQL persistence
- Single background consumer

Current limitations:

- In-memory queue (non-durable)
- Single consumer thread
- Single backend instance
- Notifications delivered via Slack webhook or console; additional channels (ntfy, email) planned
- Webhook delivery is at-least-once (duplicates possible if a response is lost); delivery state is persisted for visibility and startup re-drive

The next architectural milestone replaces the in-memory queue with **Apache Kafka**, enabling durable messaging, consumer groups, replay capability, and horizontal scaling.

---

# Documentation

Detailed documentation is available in the `docs/` directory.

- Architecture
- Architectural Decisions (ADRs)
- Project Status
- Load Test Results
- API Reference
- Current Task
- Roadmap

---

# Notification Delivery — Current Status Update (2026-08-10)

This addendum records verification status for the **Multi-Channel Notification Delivery** milestone. It is appended without modifying any earlier content.

- **Implemented and verified:** real Slack Incoming Webhook delivery, console fallback, the `NotificationChannel` abstraction, asynchronous delivery on a dedicated bounded worker pool, persisted `PENDING / SENT / FAILED` delivery status, bounded retries with exponential backoff + jitter, per-channel HTTP timeouts, Slack handling for 2xx / 429 (`Retry-After`) / 5xx / network errors / non-retryable 4xx, startup re-drive of stale `PENDING` deliveries, and transactional creation of notifications + delivery records with dispatch only after commit.
- **Frontend:** delivery status is surfaced per channel (badges with attempt counts/errors) and in the bell drawer.
- **API/OpenAPI:** `GET /notifications` returns `deliveries[]`; OpenAPI documents the delivery objects.
- **Verification:** 25 automated JUnit 5 tests pass; `./gradlew build` passes (all subprojects); frontend `vite build` passes; E2E verified with a real backend and a fake Slack webhook (success, failure-with-retries, startup re-drive); real Slack delivery verified (`slack=SENT`, one attempt, no error).
- **Current limitation:** Slack webhook delivery is at-least-once and can theoretically duplicate a message if the HTTP response is lost.
- **Planned:** ntfy as a second provider — planned, not implemented.