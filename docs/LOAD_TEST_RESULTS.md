# Load Test Results

This document summarizes the load test methodology and findings captured in the repository for the alert monitoring service and its standalone simulator.

## Methodology

The load tests were executed by the Java-based simulator in the simulator subproject. The simulator sends real HTTP requests to the backend `/events` endpoint using multiple threads and reports aggregate throughput plus approximate latency percentiles.

### How the simulator works

- It runs as a standalone Java process.
- It sends POST requests to the backend over real HTTP.
- It supports configurable `rate`, `threads`, `declineRate`, `duration`, `retries`, and `backoffMs`.
- It records sent requests, successful requests, failed requests, retries, and approximate latency percentiles.

### Test setup assumptions

The documented tests were run against:

- a local PostgreSQL database
- a single backend instance
- the current synchronous evaluation path
- a local development environment rather than a production deployment

## Hardware assumptions

The repository does not include a machine-spec document for the benchmark runs. The documented results should therefore be interpreted as relative performance observations from a local development environment rather than as production-grade benchmark numbers.

### Inferred assumptions from the repository

- The backend and PostgreSQL were running locally on the same machine environment.
- The simulator was running locally and generating load against the local API.
- No dedicated load-test infrastructure or distributed deployment was involved.

## Scenarios tested

| Scenario | Target rate | Decline rate | Threads | Duration | Purpose |
|---|---:|---:|---:|---:|---|
| Realistic traffic | 2,000 events/sec | 8% | Not specified in the note | Not specified | Establish a healthy baseline under moderate load |
| Higher load | 8,000 events/sec | 8% | 100 | Not specified | Measure sustained throughput and latency near the observed ceiling |
| Overload | 15,000 events/sec | 100% | 300 | Not specified | Stress the system beyond its comfortable operating range |

## Throughput and latency summary

| Scenario | Observed throughput | p50 latency | p95 latency | p99 latency | Outcome |
|---|---:|---:|---:|---:|---|
| Realistic traffic | Not explicitly stated | Not explicitly stated | Not explicitly stated | ~39 ms | Healthy and stable |
| Higher load | ~7,600 events/sec | Not explicitly stated | Not explicitly stated | ~41 ms | Sustained near the practical ceiling with zero failures |
| Overload | ~1,186 events/sec | Not explicitly stated | Not explicitly stated | ~2,576 ms | Severe degradation, still zero failures |

## Bottlenecks

| Bottleneck | Where it appears | Why it occurred |
|---|---|---|
| Rule evaluation cost | High-match-rate scenarios | Each incoming event triggers synchronous evaluation, and the evaluation path performs work per matching rule. |
| Window counting cost | High-match-rate scenarios | The repository notes that the initial implementation effectively re-scanned or evaluated the window on each relevant event, which becomes expensive as the window grows. |
| Synchronous request path | Under overload | Event ingestion and evaluation happen inline in the request handler, so the caller waits for the full processing path to complete. |
| Single-instance architecture | All stress scenarios | The backend runs as a single process, so there is no distributed buffering or parallel evaluation layer to absorb bursts. |

## Why each bottleneck occurred

### 1. Rule evaluation cost
The evaluator runs for each incoming event and checks matching active rules. Under higher match rates, the number of evaluations increases quickly, so the service spends more time evaluating rules than it would under lighter traffic.

### 2. Window counting cost
The original evaluation logic is sensitive to the size of the time window and the number of matching events. As the window grows, the work needed to determine whether a threshold has been crossed increases, which raises latency and lowers throughput.

### 3. Synchronous request path
The event ingestion endpoint performs persistence and evaluation in the same request flow. Because the caller waits for that work to finish, the backend effectively becomes the bottleneck and can slow down upstream traffic under load.

### 4. Single-instance deployment
The repository’s architecture is single-instance and local-development oriented. There is no queue, worker pool, or multi-node coordination to absorb bursts or keep the main request path responsive under sustained overload.

## Observations

- The system did not fail with outright request errors during the documented stress test; instead, it degraded by increasing latency and reducing throughput.
- Alert generation itself was not the dominant bottleneck. The hot path was evaluation overhead.
- The system handled realistic traffic well and showed stable performance at moderate loads.
- Under severe overload, the service became slower and less productive rather than failing fast, which is consistent with a synchronous, closed-loop design.

## Conclusions

The documented load tests suggest that the current implementation is viable for a lightweight local MVP and modest traffic, but it is not yet designed for high-throughput or bursty production workloads. The main architectural issue is not alert creation, but the synchronous evaluation path and the cost of per-event window evaluation. The repository’s later improvements—such as a rule cache and pre-aggregated count buckets—directly address these concerns by reducing the cost of the hot path.

## Summary

| Area | Finding |
|---|---|
| Baseline behavior | Healthy under realistic workloads |
| Peak observed throughput | Around 7,600 events/sec in the higher-load scenario |
| Stress behavior | Throughput collapsed under extreme overload, with very high p99 latency |
| Primary bottleneck | Evaluation overhead in the synchronous request path |
| Overall assessment | Good MVP behavior, not yet a production-scale event pipeline |
