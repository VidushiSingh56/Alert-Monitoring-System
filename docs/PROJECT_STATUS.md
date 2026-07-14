# Alert Monitoring — Project Status

_Last updated: 2026-06-21_

A mini "Datadog-style" alerting system: ingests business events, evaluates rules,
opens alerts when an event type exceeds a threshold within a time window, and
tracks the alert lifecycle. Includes a React dashboard and a standalone load
simulator.

---

## 1. Current state — what's built ✅

### Backend (Java + Javalin + PostgreSQL) — `:7070`
- **Event ingestion** — `POST /events`; evaluation runs **synchronously** on ingest.
- **Rules CRUD** — create / list / get / update / soft-delete (`is_active` flag).
- **Rule engine** — windowed count; alert fires when count **> threshold** within `windowMinutes`.
- **Alert lifecycle** — OPEN → ACK → RESOLVED (`/alerts/{id}/acknowledge`, `/resolve`).
- **Idempotency** — one OPEN alert per rule (partial unique index).
- **Resolve-boundary counting** — resolving an alert resets the counter; only events
  after the last alert's lifecycle timestamp count toward the next one.
- **Notifications** — persisted per opened alert (`GET /notifications`); delivery is a log line.
- **Dashboard metrics** — `GET /dashboard` (open/resolved alerts, active rules, events last hour).
- **Rule cache** — active rules are loaded into memory and indexed by event type for faster evaluation.
- **Hot-path counting** — per-minute `event_counts` buckets are maintained during ingest to reduce evaluation cost.
- **Cache diagnostics** — `GET /internal/cache` exposes cache read/write/rebuild metrics.
- **Swagger UI** — `/swagger`; hand-maintained OpenAPI spec.
- Schema auto-applied on startup; env-driven config (`DB_URL`/`DB_USER`/`DB_PASSWORD`); CORS enabled.
### Rule evaluation
- Hybrid event counting strategy:
  - Uses pre-aggregated `event_counts` for complete minute buckets.
  - Uses an exact `COUNT(*)` over raw events for the partial boundary minute after alert resolution.
  - Preserves scalability while fixing sub-minute boundary correctness.

### Frontend (React + Vite) — `:5173`
- Pages: Dashboard, Rules, Event Simulator, Alerts, Notifications.
- Auto-refreshing metrics; snackbar toast when a new alert/notification arrives.
- Rich in-app toast notification system:
  - Multiple stacked toasts.
  - Slide-in/slide-out animations.
  - Auto-dismiss and manual dismiss.
  - Maximum visible toast limit.

### Load simulator (standalone Java subproject)
- Mimics an upstream microservice: POSTs events over real HTTP.
- Configurable `--rate`, `--threads`, `--declineRate`, `--duration`, `--retries`, `--backoffMs`.
- Retry + exponential backoff; reports throughput and p50/p95/p99 latency.

---

## 2. What's been validated 🔬

End-to-end pipeline verified under load (single laptop, local Postgres):

| Scenario | Result |
|---|---|
| Realistic traffic (2,000 ev/s, 8% decline) | p99 ~39ms, 0 failures — healthy |
| Higher load (8,000 ev/s target, 8% decline, 100 threads) | sustained ~7,600 ev/s, p99 41ms, 0 failures — **throughput ceiling ~7,600 ev/s** |
| Overload (15,000 ev/s target, **100% decline**, 300 threads) | throughput **collapsed to ~1,186 ev/s**, p99 **2,576ms**, degraded over time, still 0 failures |

**Key findings:**
- Alert generation is **not** the bottleneck — per-event evaluation is.
- At realistic match rates the system is fast and degrades gracefully (backpressure, no errors).
- At **high match rate** (large fraction of events matching a rule), the per-event
  `COUNT(*)` over a growing window becomes the bottleneck → latency bubbles up, throughput collapses.
- Failures never appear because the design is synchronous/closed-loop: overload shows
  up as **higher latency + lower throughput**, not errors or dropped events.

---

## 3. Known limitations / production gaps 

Ordered by impact.

### Correctness / reliability (blockers)
1. **No event idempotency.** Retried events (e.g. after a timeout) are double-counted →
   inflated counts / false alerts. Needs a client-supplied idempotency key, unique-indexed.
2. **Synchronous, un-buffered ingestion.** Evaluation runs inline on `POST /events`. Cannot
   absorb bursts; under overload it slows every caller (and, in production, would cascade
   to upstream services). No durability if Postgres is briefly down.
3. **`COUNT(*)`-per-event doesn't scale with match rate.** Re-scans the window on every
   matching event; cost grows with rows in the window. Needs pre-aggregated rolling counts.
4. **Unbounded `events` table.** No retention / partitioning; count queries degrade as it grows.

### Operational
5. **No authentication / rate limiting** on the API.
6. **No automated tests.**
7. **Schema-on-startup** instead of versioned migrations (Flyway/Liquibase).
8. **CORS `anyHost`** — dev-only; lock down for prod.
9. **Notifications are log + DB rows only** — no real delivery (email/Slack/PagerDuty).
10. **No observability** — no metrics export, structured logs, tracing, or dependency health.
11. **Single instance, no HA**; small DB connection pool (10); DB errors throw `RuntimeException`.

### Behavioral (product decisions, not bugs)
- Once an alert is OPEN, the rule goes silent until resolved (anti-spam). No escalation,
  auto-resolve/re-arm, or re-notify on worsening. Confusing during demos ("re-run does nothing").

---

## 4. Roadmap — what it needs next 🗺️

**Phase 3 — scale & reliability (motivated by the load tests above)**
- [ ] Raise/tune **DB connection pool**; re-test to quantify pool vs. query bottleneck.
- [ ] **Event idempotency key** to prevent double-counting on retries.
- [ ] **Async ingestion via a queue** (Kafka/queue) — fire-and-forget producer, burst absorption,
      durability, async evaluation + notification. (Currently out of scope.)
- [ ] **Burst/spike mode** in the simulator to test behavior *above* the ceiling.

**Phase 4 — production hardening**
- [ ] Auth + rate limiting; lock down CORS.
- [ ] Versioned schema migrations.
- [ ] Real notification delivery channels.
- [ ] Observability (metrics, structured logs, tracing).
- [ ] Automated tests.
- [ ] Event retention / partitioning.
- [ ] Alert escalation / auto-resolve / re-notify behaviors.

---

## 5. Out of scope (current)
Message queues, real-time websockets, multi-region/HA, authentication.

## 6. How to run
See [README.md](README.md). 
Backend: `./gradlew run` (`:7070`). 
Frontend: `cd frontend && npm run dev` (`:5173`). 
Simulator: `./gradlew :simulator:run --args="--rate 2000 --threads 40 --declineRate 8 --duration 60"`.
