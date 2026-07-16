# Load Test Results

_Last updated: 2026-07-16_

This document summarizes the load testing methodology, benchmark results, and performance observations for the Alert Monitoring System.

The benchmarks reflect the current implementation, including:

- Rule Cache
- Hybrid Event Counting
- Resolve-boundary correctness fix
- Event Idempotency
- Duplicate delivery simulation
- HikariCP connection pool tuning

---

# 1. Methodology

The load tests were executed using the standalone Java simulator located in the `simulator` subproject.

The simulator generates real HTTP traffic against the backend `/events` endpoint while collecting throughput and latency statistics.

## Simulator capabilities

The simulator supports configurable:

- `--rate`
- `--threads`
- `--declineRate`
- `--duplicateRate`
- `--duration`
- `--retries`
- `--backoffMs`

Every logical business event receives a unique UUID (`eventId`).

When duplicate delivery is enabled, the simulator intentionally resends the same logical event using the same `eventId`, simulating **at-least-once delivery** commonly found in distributed systems.

Metrics collected include:

- Events sent
- Successful requests
- Failed requests
- Retry count
- Throughput
- p50 latency
- p95 latency
- p99 latency

---

# 2. Test Environment

The benchmarks were executed on a local development machine.

Environment:

- Single backend instance
- Local PostgreSQL database
- Java 20
- Javalin backend
- HikariCP connection pool
- Local simulator process
- No distributed infrastructure

These results should be interpreted as comparative engineering measurements rather than production-scale benchmarks.

---

# 3. Test Scenarios

| Scenario | Target Rate | Threads | Duplicate Rate | Duration | Purpose |
|-----------|------------:|---------:|---------------:|----------:|---------|
| Baseline | 2,000 ev/s | 40 | 0% | 60 s | Validate healthy operation |
| High Throughput | 8,000 ev/s | 100 | 0% | 60 s | Measure sustained throughput |
| Duplicate Delivery | 8,000 ev/s | 100 | 20% | 60 s | Validate idempotent ingestion under load |
| Overload | Pending | — | — | — | To be rerun after future optimizations |

---

# 4. Throughput & Latency

| Scenario | Achieved Throughput | p50 | p95 | p99 | Failures |
|-----------|--------------------:|----:|----:|----:|---------:|
| Baseline | **1,699 ev/s** | 5 ms | 29 ms | 105 ms | 0 |
| High Throughput | **2,884 ev/s** | 27 ms | 67 ms | 97 ms | 0 |
| Duplicate Delivery | **2,668 ev/s** | 30 ms | 72 ms | 115 ms | 0 |
| Overload | Pending | — | — | — | — |

---

# 5. Performance Improvements

The implementation has evolved through multiple optimization milestones.

| Optimization | Performance Impact |
|--------------|--------------------|
| Rule Cache | Eliminated database reads during rule lookup. |
| Hybrid Event Counting | Replaced repeated full-window scans with minute-level aggregation plus exact boundary counting. |
| Resolve-boundary fix | Preserved correctness after alert resolution without sacrificing aggregation performance. |
| Database-Enforced Idempotency | Prevented duplicate event processing during retries and duplicate deliveries. |
| HikariCP Pool Tuning | Increasing the connection pool size improved throughput under sustained concurrent load. |

---

# 6. Current Bottlenecks

| Bottleneck | Description |
|------------|-------------|
| Synchronous Rule Evaluation | Clients wait until rule evaluation completes before receiving an HTTP response. |
| Database Persistence | Every event performs transactional database writes. |
| Connection Pool Size | Throughput depends on available database connections under high concurrency. |
| Single Backend Instance | No horizontal scaling or buffering layer exists. |

---

# 7. Observations

## Baseline Traffic

The system performs reliably under realistic traffic levels with low latency and zero failures.

---

## Sustained High Throughput

The optimized implementation remains stable under sustained concurrent load.

Hybrid counting and rule caching substantially reduce evaluation overhead compared to the original implementation.

---

## Duplicate Delivery

Duplicate deliveries were intentionally generated using repeated `eventId` values.

Validation confirmed:

- duplicate events were acknowledged successfully
- duplicate events were not persisted
- minute buckets were not updated
- rule evaluation did not execute
- alerts were not duplicated
- notifications were not duplicated

Exactly-once processing semantics for logical business events were successfully validated.

---

## Connection Pool Tuning

During duplicate-delivery testing, the default HikariCP pool size became a bottleneck under sustained concurrency.

Increasing the connection pool size improved throughput and eliminated connection acquisition timeouts observed during earlier benchmark runs.

---

# 8. Conclusions

The implementation has significantly improved since the initial benchmark results.

Key architectural optimizations—including rule caching, hybrid event counting, and database-enforced idempotency—have reduced hot-path overhead while improving correctness under duplicate delivery scenarios.

The primary scalability limitation is no longer event counting itself, but the synchronous request-processing model.

The next major architectural milestone is introducing asynchronous ingestion through a message queue, allowing request acknowledgement to be decoupled from rule evaluation.

---

# 9. Summary

| Area | Finding |
|------|---------|
| Rule Lookup | Cached in memory |
| Event Counting | Hybrid minute buckets + exact boundary counting |
| Event Idempotency | Database-enforced using `eventId` |
| Duplicate Delivery | Successfully validated |
| Alert Idempotency | Prevents duplicate OPEN alerts |
| Baseline Performance | Stable with low latency |
| Current Bottleneck | Synchronous request processing |
| Next Optimization | Queue-backed asynchronous ingestion |