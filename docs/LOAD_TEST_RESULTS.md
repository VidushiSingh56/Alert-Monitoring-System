# Load Test Results

_Last updated: 2026-07-18_

This document summarizes the load testing methodology, benchmark results, and performance observations for the Alert Monitoring System.

The benchmarks reflect the current implementation, including:

- Rule Cache
- Hybrid Event Counting
- Resolve-boundary correctness fix
- Database-Enforced Event Idempotency
- Duplicate delivery simulation
- Asynchronous event processing
- HikariCP connection pool tuning

---

# 1. Methodology

Load testing was performed using the standalone Java simulator located in the `simulator` subproject.

The simulator generates real HTTP traffic against the backend `/events` endpoint while collecting throughput and latency statistics.

## Simulator Capabilities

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

Benchmarks were executed on a local development machine.

Environment:

- Single backend instance
- Local PostgreSQL database
- Java 20
- Javalin backend
- HikariCP connection pool
- In-memory BlockingQueue
- Background consumer thread
- Local simulator process

These results should be interpreted as comparative engineering measurements rather than production-scale benchmarks.

---

# 3. Test Scenarios

The same benchmark scenarios were executed against both the synchronous and asynchronous implementations.

| Scenario | Target Rate | Threads | Duplicate Rate | Duration | Purpose |
|-----------|------------:|---------:|---------------:|----------:|---------|
| Baseline | 2,000 ev/s | 20 | 0% | 60 s | Validate healthy operation |
| Baseline + Duplicates | 2,000 ev/s | 20 | 20% | 60 s | Validate idempotency |
| High Throughput | 8,000 ev/s | 100 | 0% | 60 s | Measure sustained throughput |
| High Throughput + Duplicates | 8,000 ev/s | 100 | 20% | 60 s | Validate performance under duplicate delivery |

---

# 4. Benchmark Results

## Synchronous vs Asynchronous

| Scenario | Sync Throughput | Async Throughput | Observation |
|-----------|----------------:|-----------------:|-------------|
| Baseline | **1,643 ev/s** | **1,486 ev/s** | Similar performance; async introduces small queue overhead. |
| Baseline + Duplicates | **1,975 ev/s** | **1,919 ev/s** | Nearly identical throughput. |
| High Throughput | **1,682 ev/s** | **1,915 ev/s** | Async performs better under sustained concurrency. |
| High Throughput + Duplicates | **2,140 ev/s** | **2,467 ev/s** | Async shows the largest improvement. |

---

## Latency (Synchronous)

| Scenario | p50 | p95 | p99 |
|-----------|----:|----:|----:|
| Baseline | 3 ms | 10 ms | 15 ms |
| Baseline + Duplicates | 2 ms | 9 ms | 13 ms |
| High Throughput | 54 ms | 101 ms | 143 ms |
| High Throughput + Duplicates | 49 ms | 83 ms | 116 ms |

---

## Latency (Asynchronous)

| Scenario | p50 | p95 | p99 |
|-----------|----:|----:|----:|
| Baseline | 3 ms | 11 ms | 17 ms |
| Baseline + Duplicates | 2 ms | 10 ms | 15 ms |
| High Throughput | 47 ms | 84 ms | 117 ms |
| High Throughput + Duplicates | 39 ms | 73 ms | 101 ms |

---

# 5. Performance Improvements

The implementation evolved through several optimization milestones.

| Optimization | Performance Impact |
|--------------|--------------------|
| Rule Cache | Eliminated database reads during rule lookup. |
| Hybrid Event Counting | Reduced repeated full-window scans using minute-level aggregation with exact boundary counting. |
| Resolve-Boundary Fix | Preserved correctness after alert resolution. |
| Database-Enforced Idempotency | Prevented duplicate event processing. |
| HikariCP Pool Tuning | Improved throughput under sustained concurrency. |
| Asynchronous Event Processing | Removed rule evaluation from the HTTP request path, improving throughput under higher load. |

---

# 6. Current Bottlenecks

Following asynchronous processing, the primary bottlenecks shifted.

| Bottleneck | Description |
|------------|-------------|
| Database Persistence | Every event still performs transactional database writes during ingestion. |
| Event Aggregation | Minute bucket updates remain synchronous. |
| Connection Pool Size | Database concurrency depends on available connections. |
| Single Consumer Thread | Background processing is currently limited to one worker. |
| In-Memory Queue | Queue is not durable and cannot scale across multiple instances. |

---

# 7. Observations

## Baseline Traffic

Both synchronous and asynchronous implementations performed similarly under moderate load.

Because event persistence and aggregation dominate request processing, removing rule evaluation alone produced only modest improvements.

---

## Sustained High Throughput

Under higher concurrency, asynchronous processing consistently achieved higher throughput and improved tail latency.

Removing rule evaluation from the request path reduced contention on HTTP request threads.

---

## Duplicate Delivery

Duplicate deliveries were generated using repeated `eventId` values.

Validation confirmed:

- duplicate events were acknowledged
- duplicate events were not persisted
- minute buckets were not updated
- duplicate events were not published to the queue
- rule evaluation did not execute
- alerts were not duplicated
- notifications were not duplicated

Exactly-once processing for logical business events was successfully validated.

---

## Asynchronous Processing

The producer-consumer architecture successfully decoupled ingestion from downstream processing.

Incoming requests complete after:

- persistence
- aggregation updates
- queue publication

Rule evaluation, alert generation, and notification persistence execute independently in the background consumer.

---

# 8. Conclusions

The project has evolved from a synchronous request-processing model to an asynchronous producer-consumer architecture.

Benchmarking shows:

- comparable performance under moderate load
- improved throughput under sustained concurrency
- improved tail latency during higher traffic
- successful preservation of idempotency guarantees

The current implementation demonstrates the architectural benefits of asynchronous processing while keeping PostgreSQL as the system of record.

The dominant synchronous work during ingestion is now database persistence and aggregation updates rather than rule evaluation.

---

# 9. Future Work

Current implementation limitations include:

- in-memory queue
- single consumer thread
- non-durable messaging

The next architectural milestone replaces the in-memory queue with Kafka, enabling:

- durable event buffering
- horizontal consumer scaling
- replay capability
- fault tolerance
- independent scaling of ingestion and processing

---

# 10. Summary

| Area | Finding |
|------|---------|
| Rule Lookup | Cached in memory |
| Event Counting | Hybrid aggregation with exact boundary counting |
| Event Idempotency | Database-enforced using `eventId` |
| Duplicate Delivery | Successfully validated |
| Alert Idempotency | One OPEN alert per rule |
| Processing Model | Asynchronous producer-consumer |
| Primary Bottleneck | Database persistence and aggregation |
| Next Optimization | Kafka-backed durable messaging |