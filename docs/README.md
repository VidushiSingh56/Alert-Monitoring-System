# Alert Monitoring

A mini **Datadog-style Alert Monitoring System** built with **Java, Javalin, PostgreSQL, and React**.

The system ingests business events, evaluates configurable alerting rules, opens alerts when thresholds are exceeded within sliding time windows, and manages the complete alert lifecycle (**OPEN → ACKNOWLEDGED → RESOLVED**).

The current implementation includes:

- Rule cache with lock-free hot-path lookups
- Hybrid event counting using minute-level aggregation
- Database-enforced event idempotency
- Duplicate delivery handling
- Alert lifecycle management
- Standalone Java load simulator
- Interactive Swagger API documentation

- **Backend** — Java + Javalin REST API, PostgreSQL storage (**http://localhost:7070**)
- **Frontend** — React + Vite dashboard (**http://localhost:5173**)

---

# Features

## Backend

- Event ingestion API
- Rule CRUD operations
- Sliding-window alert evaluation
- Rule cache using immutable snapshots
- Hybrid event counting
- Event idempotency using UUID-based event identifiers
- Alert lifecycle management
- Notification persistence
- Dashboard metrics
- Swagger/OpenAPI documentation

## Frontend

- Dashboard
- Rules management
- Event simulator
- Alerts
- Notifications
- Live toast notifications

## Performance

- Standalone Java load simulator
- Duplicate delivery simulation
- Retry with exponential backoff
- Throughput and latency reporting (p50 / p95 / p99)

---

# Prerequisites

| Tool | Version | Notes |
|------|---------|-------|
| JDK | 17+ | Backend targets Java 17 bytecode |
| Gradle | Wrapper (`./gradlew`) | No installation required |
| Node + npm | Node 20+ | Frontend |
| PostgreSQL | 14+ | Local instance on port 5432 |

---

# One-Time Setup

## 1. Create PostgreSQL Role & Database

```bash
psql -d postgres -c "CREATE ROLE alerting_user LOGIN;"
psql -d postgres -c "CREATE DATABASE alerting OWNER alerting_user;"
```

The database schema is created automatically when the backend starts.

---

## 2. Install Frontend Dependencies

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

Runs on:

```
http://localhost:7070
```

Swagger UI:

```
http://localhost:7070/swagger
```

---

## Frontend

```bash
cd frontend
npm run dev
```

Runs on:

```
http://localhost:5173
```

---

## Load Simulator

Example:

```bash
./gradlew :simulator:run --args="--rate 2000 --threads 40 --declineRate 8 --duration 60"
```

Example with duplicate delivery:

```bash
./gradlew :simulator:run --args="--rate 8000 --threads 100 --declineRate 8 --duplicateRate 20 --duration 60"
```

---

# Configuration

Backend environment variables:

| Variable | Default |
|----------|---------|
| DB_URL | jdbc:postgresql://localhost:5432/alerting |
| DB_USER | alerting_user |
| DB_PASSWORD | *(empty)* |

Frontend:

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
| POST | `/events` | Ingest an event (idempotent) |
| GET | `/events` | List events |
| GET | `/alerts` | List alerts |
| GET | `/alerts/{id}` | Get alert |
| PATCH | `/alerts/{id}/acknowledge` | Acknowledge alert |
| PATCH | `/alerts/{id}/resolve` | Resolve alert |
| GET | `/notifications` | List notifications |
| GET | `/dashboard` | Dashboard metrics |
| GET | `/internal/cache` | Rule cache diagnostics |

Interactive documentation:

```
http://localhost:7070/swagger
```

---

# Event Processing Pipeline

Every logical business event carries a unique **eventId (UUID)**.

```
Client
    │
POST /events
    │
    ▼
EventService
    │
    ▼
Duplicate?
 ┌──────┴──────┐
 │             │
Yes           No
 │             │
Return     Persist Event
             │
             ▼
     Update event_counts
             │
             ▼
      Rule Cache Lookup
             │
             ▼
 Hybrid Event Counting
             │
             ▼
      Alert Generation
             │
             ▼
 Notification Creation
```

Only newly ingested events participate in rule evaluation.

Duplicate deliveries are acknowledged but ignored.

---

# Rule Evaluation

The evaluation engine combines three optimizations.

## Rule Cache

Active rules are cached in memory and indexed by event type.

Reads are lock-free using immutable snapshots published through a `volatile` reference.

Updates rebuild the cache atomically after database writes.

---

## Hybrid Event Counting

Threshold evaluation combines:

- minute-level aggregated buckets (`event_counts`)
- exact `COUNT(*)` over the active boundary minute

This preserves correctness after alert resolution while avoiding expensive full-window scans.

---

## Alert Idempotency

Only one OPEN alert may exist per rule.

A partial unique database index guarantees duplicate OPEN alerts cannot be created.

---

# Event Idempotency

Every logical business event carries a client-generated UUID (`eventId`).

PostgreSQL enforces uniqueness using:

```text
events.event_id UNIQUE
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
- do not generate duplicate alerts
- do not generate duplicate notifications

This provides exactly-once processing semantics for logical business events.

---

# Frontend

| Page | Description |
|------|-------------|
| Dashboard | Metrics overview |
| Rules | Rule management |
| Event Simulator | Send test events |
| Alerts | Alert lifecycle management |
| Notifications | Notification feed |

---

# Project Structure

```
alertMonitoring/
│
├── src/
│   ├── App.java
│   ├── config/
│   ├── evaluation/
│   ├── rule/
│   ├── event/
│   ├── alert/
│   ├── notification/
│   ├── dashboard/
│   └── resources/schema.sql
│
├── simulator/
│   ├── Simulator.java
│   └── Metrics.java
│
├── frontend/
│   ├── src/
│   └── package.json
│
├── docs/
│
├── build.gradle
├── settings.gradle
└── gradlew
```

---

# Current Architecture

Current implementation characteristics:

- Synchronous event ingestion
- Rule cache
- Hybrid event counting
- Database-enforced idempotency
- PostgreSQL persistence
- Single backend instance

The next architectural milestone introduces asynchronous event ingestion using a durable message queue (Kafka or equivalent) to decouple request handling from rule evaluation.

---

# Additional Documentation

For detailed documentation, see:

- [Architecture](docs/ARCHITECTURE.md)
- [Architectural Decisions](docs/DECISIONS.md)
- [Project Status](docs/PROJECT_STATUS.md)
- [Roadmap](docs/ROADMAP.md)
- [API Reference](docs/API.md)
- [Load Test Results](docs/LOAD_TEST_RESULTS.md)
- [Current Task](docs/CURRENT_TASK.md)