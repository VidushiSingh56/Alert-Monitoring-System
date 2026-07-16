# Alert Monitoring — Project Status

_Last updated: 2026-07-16_

A mini "Datadog-style" alerting system that ingests business events, evaluates configurable rules, opens alerts when an event type exceeds a threshold within a time window, and tracks the alert lifecycle. Includes a React dashboard and a standalone Java load simulator.

---

## 1. Current state — what's built ✅

### Backend (Java + Javalin + PostgreSQL) — `:7070`

- **Event ingestion** — `POST /events`; rule evaluation currently runs **synchronously** during ingestion.
- **Event identity** — every logical business event carries a client-generated `eventId` (UUID), propagated end-to-end through the simulator, API, persistence layer, and database.
- **Idempotent event ingestion** — duplicate deliveries (same `eventId`) are detected using PostgreSQL's atomic `INSERT ... ON CONFLICT DO NOTHING` and acknowledged without re-persisting the event or re-running rule evaluation, preventing duplicate alerts, notifications, and event counts.
- **Rules CRUD** — create / list / get / update / soft-delete (`is_active` flag).
- **Rule engine** — windowed count; alert fires when count **> threshold** within `windowMinutes`.
- **Alert lifecycle** — OPEN → ACKNOWLEDGED → RESOLVED (`/alerts/{id}/acknowledge`, `/resolve`).
- **Alert idempotency** — only one OPEN alert can exist per rule (partial unique index).
- **Resolve-boundary counting** — resolving an alert resets the counting boundary; only events after the alert lifecycle timestamp contribute to the next alert.
- **Notifications** — persisted per opened alert (`GET /notifications`); delivery currently logged to the console.
- **Dashboard metrics** — `GET /dashboard` (open/resolved alerts, active rules, events last hour).
- **Rule cache** — active rules cached in memory and indexed by event type.
- **Hot-path counting** — maintains per-minute `event_counts` buckets during ingestion to reduce rule evaluation cost.
- **Cache diagnostics** — `GET /internal/cache` exposes cache read/write/rebuild metrics.
- **Swagger UI** — `/swagger`; hand-maintained OpenAPI specification.
- Schema auto-applied on startup; environment-driven configuration (`DB_URL`, `DB_USER`, `DB_PASSWORD`); CORS enabled.
- HikariCP connection pool configured with **30** database connections after load-testing and tuning.

---

### Rule evaluation

Hybrid event counting strategy:

- Uses pre-aggregated `event_counts` for complete minute buckets.
- Uses an exact `COUNT(*)` only for the active partial minute immediately after the alert resolution boundary.
- Eliminates expensive full-window scans while preserving sub-minute correctness around resolve boundaries.

---

### Frontend (React + Vite) — `:5173`

- Dashboard, Rules, Event Simulator, Alerts, and Notifications pages.
- Auto-refreshing dashboard metrics.
- Snackbar when new alerts/notifications are generated.
- Rich in-app toast notification system:
  - Multiple stacked toasts.
  - Slide-in / slide-out animations.
  - Auto-dismiss + manual dismiss.
  - Maximum visible toast limit.

---

### Load simulator (Standalone Java)

- Mimics an upstream microservice by POSTing events over HTTP.
- Configurable:
  - `--rate`
  - `--threads`
  - `--declineRate`
  - `--duplicateRate`
  - `--duration`
  - `--retries`
  - `--backoffMs`
- Generates a stable UUID (`eventId`) for every logical event; intentionally duplicated deliveries reuse the same UUID to simulate at-least-once delivery semantics.
- Retry with exponential backoff.
- Reports throughput and p50 / p95 / p99 latency.

---

## 2. What's been validated 🔬

End-to-end pipeline verified under load (single laptop, local PostgreSQL).

| Scenario | Target | Achieved | p50 | p95 | p99 | Failures | Notes |
|----------|--------|----------|-----|-----|-----|----------|-------|
| Baseline | 2,000 ev/s | **1,699 ev/s** | 5 ms | 29 ms | 105 ms | 0 | Healthy |
| High Throughput | 8,000 ev/s | **2,884 ev/s** | 27 ms | 67 ms | 97 ms | 0 | Stable sustained throughput |
| High Throughput + 20% Duplicate Deliveries | 8,000 ev/s | **2,668 ev/s** | 30 ms | 72 ms | 115 ms | 0 | Idempotency validated under load |
| Overload (15,000 ev/s, 100% declines) | Pending | — | — | — | — | — | To be rerun after latest optimizations |

---

### Key findings

- Alert generation is **not** the primary bottleneck; synchronous per-event rule evaluation dominates request latency.
- Hybrid bucket-based counting significantly reduced evaluation cost by replacing full-window scans with minute-level aggregation plus exact boundary counting.
- Event ingestion is idempotent: duplicate deliveries are processed exactly once and no longer inflate event counts or generate duplicate alerts or notifications.
- Under duplicate-delivery load, the default HikariCP connection pool became the scalability bottleneck. Increasing the pool size from **10 → 30** eliminated connection acquisition timeouts and restored stable throughput.
- At realistic traffic rates the system remains stable and degrades gracefully under sustained load.
- Because ingestion and evaluation are synchronous, overload manifests as increased latency and reduced throughput rather than dropped requests.

---

## 3. Event ingestion guarantees

- Every logical business event is identified by a client-generated `eventId` (UUID).
- Duplicate deliveries intentionally reuse the same `eventId`.
- PostgreSQL enforces uniqueness through a unique constraint on `events.event_id`.
- Duplicate deliveries are acknowledged successfully without re-persisting the event.
- Duplicate deliveries do **not** update minute buckets.
- Duplicate deliveries do **not** trigger rule evaluation.
- Duplicate deliveries do **not** generate duplicate alerts or notifications.
- Every logical event is processed exactly once.

---

## 4. Architecture decisions

- Rule evaluation intentionally remains synchronous to keep the MVP simple and easy to reason about.
- PostgreSQL serves as the system of record for events, alerts, notifications, and aggregated event counts.
- Rule metadata is cached in memory while event statistics remain database-backed.
- Idempotency is enforced at the database layer using atomic constraints rather than application-side existence checks.

---

## 5. Known limitations / production gaps

### Correctness / reliability

1. **Synchronous ingestion**
   Rule evaluation still executes inline on `POST /events`, coupling client latency to processing time and limiting burst absorption.

2. **Unbounded event storage**
   No retention, archival, or partitioning strategy for historical events.

3. **Minute-level aggregation**
   Hybrid counting is substantially more scalable than full-window scans but intentionally trades second-level precision for simplicity.

---

### Operational

1. No authentication / authorization.
2. No API rate limiting.
3. No automated tests.
4. Schema-on-startup instead of versioned migrations (Flyway/Liquibase).
5. Development CORS configuration.
6. Notifications are persisted but not delivered through real channels.
7. No observability stack (metrics, tracing, structured logging).
8. Single-instance deployment.
9. Connection pool tuning remains workload dependent.

---

### Product behavior

- Once an alert is OPEN, the rule remains silent until the alert is resolved.
- No escalation, cooldown, auto-resolve, or re-notification strategy.

---

## 6. Roadmap 🗺️

### Phase 3 — Scale & Reliability

- [x] Introduce end-to-end event identity (`eventId`).
- [x] Implement idempotent event ingestion.
- [x] Extend simulator with configurable duplicate deliveries.
- [x] Validate idempotency under load.
- [ ] Continue connection pool tuning under increasing concurrency.
- [ ] Introduce asynchronous ingestion via Kafka (or similar queue) to decouple ingestion from rule evaluation.
- [ ] Add configurable burst/spike mode to the simulator.
- [ ] Benchmark queue-backed architecture against synchronous ingestion.

---

### Phase 4 — Production Hardening

- [ ] Authentication & authorization.
- [ ] API rate limiting.
- [ ] Flyway/Liquibase migrations.
- [ ] Real notification channels (Email / Slack / PagerDuty).
- [ ] Observability (Prometheus, structured logs, tracing).
- [ ] Automated integration and load tests.
- [ ] Event retention / partitioning.
- [ ] Alert escalation, cooldown, and auto-resolve strategies.

---

## 7. Out of scope (current)

- Multi-region deployment.
- High availability / clustering.
- Real-time WebSockets.
- Distributed stream processing.
- Authentication (until Phase 4).

---

## 7. How to run

See `README.md`.

Backend:

```bash
./gradlew run
```

Frontend:

```bash
cd frontend
npm run dev
```

Simulator:

```bash
./gradlew :simulator:run --args="--rate 2000 --threads 40 --declineRate 8 --duplicateRate 20 --duration 60"
```
for going inside psql -> psql -U alerting_user -d postgres -> \c alerting  -> \d table_name -> 
how to delete data -> drop table and build again for now -> 

DROP TABLE IF EXISTS notifications CASCADE;
DROP TABLE IF EXISTS alerts CASCADE;
DROP TABLE IF EXISTS event_counts CASCADE;
DROP TABLE IF EXISTS events CASCADE;
DROP TABLE IF EXISTS rules CASCADE;

\dt -> for viewing tables