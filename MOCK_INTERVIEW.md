# Mock Interview — Alert Monitoring Project (SDE-1)

_Conducted: 2026-06-21 · Role: SDE-1_

A record of the mock interview: questions asked, the answers given, corrections
made under follow-up, and the key insights surfaced. Kept for project tracking
and interview prep.

**Overall verdict: clear pass for SDE-1; several answers reached SDE-2 depth.**

---

## Q1 — Project overview (warm-up)

**Question:** In 60–90 seconds, what problem does the project solve, what are the
core components, and what was your role?

**Answer given:** Datadog-inspired alert monitoring system that automatically
detects abnormal patterns (e.g. spikes in payment declines) and generates alerts
instead of relying on manual monitoring. Four components: (1) event ingestion
service (Java + Javalin), (2) threshold-based rule engine, (3) React dashboard
for managing rules and viewing alerts, (4) standalone event simulator mimicking
upstream microservices. When an event matches a rule, an alert is created and
tracked through OPEN → ACK → RESOLVED, and a notification is recorded. Built
end-to-end; also load-tested to find bottlenecks and planned optimizations.

**Feedback:** Strong opener — covered what/why/components/role, and the
"load-tested to find bottlenecks" hook signals depth.

**Coaching:** Quantify ("handles ~7,600 ev/s, p99 41ms") to sound concrete.

---

## Q2 — Data model & core logic

**Question:** Describe the schema and the main tables, then walk through exactly
what happens when one event hits `POST /events` — what queries run, how is the
alert decision made?

**Answer given:** Four tables — `events`, `rules`, `alerts`, `notifications`.
Flow: validate → insert event → fetch active rules matching the event type →
(stated: check for existing open alert and skip) → count matching events in the
window (only those after the last alert's resolve, i.e. resolve-boundary) →
if count exceeds threshold, create OPEN alert + notification; else complete.

**Feedback:** Good structure and mostly-correct happy path. But one claim was
challenged (see Q2a).

### Q2a — Follow-up / correction (interviewer pushed)

**Question:** Are you sure it "skips evaluation if an open alert exists"? Where is
the one-open-alert-per-rule guarantee actually enforced? And does this explain why
the 100%-decline load test collapsed?

**Correction made:** Acknowledged the mistake. The guarantee is enforced **at the
database level** — a **partial unique index** on open alerts plus
`ON CONFLICT DO NOTHING` on the alert insert. The engine does **not** skip the
count; it always runs `COUNT(*)`, then attempts the insert, and the index rejects
duplicates. This explains the bottleneck: at 100% decline, **every** event matched
the rule and ran the expensive `COUNT(*)` even though only one open alert could
exist — the DB rejected the duplicate, but the costly counting work was already
done. As matching events in the window grew, `COUNT(*)` got more expensive →
latency rose, throughput collapsed.

**Flow (corrected):** event → insert event → fetch matching rules →
`COUNT(*)` over window (expensive) → threshold exceeded? → try INSERT alert →
unique index says "already open → do nothing".

**Feedback:** Excellent recovery — admitted it, gave the accurate mechanism, tied
it to the load-test finding. The kind of answer that passes interviews.

---

## Q3 — Design / optimization

**Question:** Redesign the counting so it doesn't re-scan the window on every
event. Be concrete about the mechanism and where it lives — and name at least one
tradeoff or failure mode it introduces.

**Answer given:** Replace per-event `COUNT(*)` with a **pre-aggregated rolling
counter**. Maintain counts incrementally as events arrive, using **time-bucketed
counters** per event type (e.g. one bucket per minute). On a new event, increment
the current minute's bucket; to evaluate a 5-minute rule, sum the last 5 buckets
instead of scanning the table. Counters live in memory initially; move to **Redis**
in production so multiple instances share state.

**Tradeoffs given (unprompted):**
1. **Durability** — in-memory counters are lost on crash (events are still safe in
   the DB). Recovery: rebuild counters from recent events, or use a durable store
   like Redis.
2. **Bucket granularity vs accuracy** — 1-minute buckets for a 5-minute sliding
   window make counts approximate at the boundary (an event 4m59s ago and one 4m1s
   ago land in the same bucket). Smaller (1s) buckets improve accuracy but cost more
   memory and update overhead.

**Feedback:** Above the SDE-1 bar. Mechanism, increment-vs-sum split, memory→Redis
progression, and two real tradeoffs volunteered. This is the answer that separates
"memorized a pattern" from "understands it."

---

## Q4 — Correctness / idempotency

**Question:** Backend inserts an event successfully but the HTTP response is lost;
the client times out and retries the same event. (a) What goes wrong? (b) How do
you fix it (schema + insert logic)? (c) Does it handle two retries at the same time?

**Answer given:**
- **(a)** Not idempotent today — the retry looks like a new event, gets inserted
  again, inflates the count → false or early alerts.
- **(b)** Add an **idempotency key** (upstream-generated UUID) sent with every
  event; add an `idempotency_key` column with a **unique index**; use
  `INSERT ... ON CONFLICT (idempotency_key) DO NOTHING`. First time inserts; a retry
  with the same key conflicts and is ignored.
- **(c)** The **unique constraint** handles concurrent retries: both reach the
  server, only one transaction inserts the row, the other hits the constraint and
  `ON CONFLICT DO NOTHING` prevents a duplicate.

**Feedback:** Spot on and consistent with the alert-dedup approach. Correctly let
the DB constraint be the concurrency control rather than hand-rolling locks.

---

## Q5 — Async processing (capstone)

**Question:** Move evaluation behind a queue. (a) Sketch the new flow. (b) Queues
are at-least-once — how does that interact with Q4? (c) With multiple consumer
instances, what new correctness problem appears in the rolling counter?

**Answer given:**
- **(a)** Split ingestion from processing:
  `producer → POST /events → ingestion service → persist event → publish event id
  to queue → return 202 Accepted → queue → alert consumer → update rolling counter
  → evaluate rules → create alerts → create notifications`.
  `POST /events` now: validate → check idempotency → store event → publish →
  return **202** immediately. Client no longer waits for evaluation.
- **(b)** At-least-once means a consumer may receive the same event twice (e.g.
  updates the counter, then crashes before acking → queue redelivers). Same
  idempotency principle: each event has a unique ID; consumer tracks processed IDs;
  a redelivered ID is ignored — processed once from the app's POV.
- **(c)** **Race condition / lost update** on the counter: consumers A and B both
  read 99, both write 100, but the answer should be 101. Fix with **atomic
  operations** — `UPDATE counter SET count = count + 1` at the DB, or Redis
  `HINCRBY` (atomic increments, no lost updates).

**Feedback:** Near-complete. Correct flow, correctly tied at-least-once to
idempotency with the canonical crash-before-ack example, and nailed the lost-update
race with two valid atomic fixes. The OS-synchronization framing was a nice touch.

### Q5 — Senior-level follow-up (interviewer raised)

**Observation:** The dedup check in (b) and the increment in (c) **collide** — "check
if processed, then increment" is itself a **check-then-act** that two consumers can
race on. The dedup check *and* the increment must be atomic *together*.

**Correction made:** Agreed — the earlier solution still has a race because dedup
check and counter increment are separate operations; two consumers could both see
"not processed" and both increment. Fix: make them atomic as a single unit — a DB
transaction with a unique constraint on the processed event ID (the unique insert
succeeding is what gates the increment), or an atomic Redis operation / Lua script
that checks-marks-processed and increments together.

**Feedback:** Identifying both problems independently is strong for SDE-1; spotting
the collision proactively would be senior-level.

---

## Q6 — Reflection

**Question:** (a) Hardest bug or the decision you went back and forth on most, and
how you resolved it. (b) One thing you'd design differently from day one.

**Answer given:**
- **(a)** Hardest wasn't the APIs — it was **alert lifecycle semantics**. Initially,
  after resolving an alert, old events still in the window were counted, so the next
  event could immediately reopen it. That wasn't desired — a resolved alert should
  start a fresh monitoring cycle. Redesigned evaluation so only events occurring
  after the alert's lifecycle timestamp count toward the next threshold (changed both
  the query and the engine). Lesson: business semantics are often harder than CRUD.
  Also called out the load-test insight: throughput collapsed with no failures →
  root cause was repeated `COUNT(*)` per matching event, not alert creation → drove
  the roadmap toward rolling counters, idempotency, async.
- **(b)** Would design the **ingestion pipeline asynchronously from day one**. The
  initial synchronous design was simpler to build/validate, but became the bottleneck
  under bursts; an event-driven architecture would make scaling and multi-consumer
  optimization easier.

**Feedback:** Substantive and honest. The resolve-boundary story and "business logic
is harder than CRUD" is a mature takeaway.

**Coaching on (b):** A strong *alternative* answer is to **defend the incremental
approach**: building synchronous first was the right call — simpler to validate
correctness, and the load test told you exactly when async was justified. Sometimes
the best answer to "what would you change" is a reasoned "nothing — here's why."

---

## Scorecard

| Dimension | Rating |
|---|---|
| Communication / clarity | ⭐⭐⭐⭐½ |
| Knows own system | ⭐⭐⭐⭐ |
| Debugging / analysis | ⭐⭐⭐⭐⭐ |
| Design / optimization | ⭐⭐⭐⭐⭐ |
| Concurrency fundamentals | ⭐⭐⭐⭐ |
| Reflection / maturity | ⭐⭐⭐⭐½ |

### Strengths
- Let the data drive design (didn't add a cache until the load test justified it).
- Recovered well under pushback — corrected without getting defensive.
- Connected fundamentals (OS synchronization) to practice.

### Areas to sharpen
1. **Pre-empt "check-then-act"** — whenever "check X then do Y" spans threads/consumers,
   immediately say "those must be atomic together."
2. **Quantify proactively** — drop numbers unasked (~7,600 ev/s, p99 41ms).
3. **Defend incremental choices** — "nothing, and here's why" is a valid answer.
4. **Precision on terms** — resolve-boundary is `GREATEST(created_at, acknowledged_at,
   resolved_at)` of the latest alert, not strictly "after resolved."
5. **Separate built vs planned** — say "I implemented X; Y is designed but not built."

---

## Key numbers to remember (for interviews)

- Realistic load (2,000 ev/s, 8% decline): **p99 ~39ms, 0 failures**.
- Throughput ceiling (8% decline): **~7,600 ev/s, p99 41ms**.
- Overload (100% decline, 15k target, 300 threads): collapsed to **~1,186 ev/s,
  p99 2,576ms**, degraded over time, still **0 failures** (graceful backpressure).
- Bottleneck: **per-event `COUNT(*)`**, not alert creation.
- `max throughput ≈ threads ÷ avg latency` (300 ÷ ~0.25s ≈ 1,200 — matched).

---

## Topics not yet covered (for a future round)
- API design (status codes, REST semantics, why `PATCH` for ack/resolve).
- System design scale-up (what breaks at 1M ev/s, multi-region, HA).
- DSA / coding (real SDE-1 loops are heavy on this).
- Rapid-fire fundamentals.
