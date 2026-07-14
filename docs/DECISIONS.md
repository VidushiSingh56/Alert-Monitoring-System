# Architectural Decisions

This document captures architectural decisions that are directly supported by the repository’s code, build files, and documentation. It does not claim broader rationale beyond what is evidenced in the project.

## 1. Why Javalin

### Context
The backend is implemented as a standalone Java service and needs a lightweight HTTP framework for routing, JSON handling, and local development.

### Decision
The project uses Javalin as the HTTP server framework.

### Alternatives considered
- A heavier framework such as Spring Boot was not chosen in the repository.
- A custom servlet-based implementation was not introduced.

### Consequences
- The backend remains small and easy to run locally.
- The service uses a light-weight web layer with simple controller-style routing.
- The architecture favors simplicity over the broader ecosystem and infrastructure features that a larger framework might provide.

## 2. Why Gradle

### Context
The repository includes a multi-part Java project with a backend application and a standalone simulator subproject.

### Decision
The project uses Gradle as the build and run system, with a committed wrapper so the build can be started without separate installation.

### Alternatives considered
- Maven is not used in the repository.
- A manual build process or ad-hoc scripts were not adopted as the primary build mechanism.

### Consequences
- The project has a consistent build and execution path for the main application and the simulator.
- Gradle supports the repository’s multi-module structure in a straightforward way.
- The build setup is aligned with a Java-first development workflow.

## 3. Why rule cache

### Context
The evaluation path is performance-sensitive because every incoming event can trigger rule evaluation. The repository explicitly documents that the hot path should avoid repeated database access for active rules.

### Decision
The system maintains an in-memory rule cache of active rules, indexed by event type, for fast lookup during evaluation.

### Alternatives considered
- Reading rules directly from PostgreSQL on every event evaluation was not chosen for the hot path.
- A fully database-driven evaluation flow was not used as the primary design.

### Consequences
- Event evaluation can resolve matching rules from memory instead of the database.
- The cache improves the hot-path read cost for frequently evaluated event types.
- The design introduces cache maintenance logic and a write-through path to keep the cache consistent with the database.

## 4. Why pre-aggregated counts

### Context
The system evaluates counts over time windows, and the repository explicitly calls out the cost of counting over a growing raw-event window.

### Decision
The implementation maintains per-minute event count buckets in a table called event_counts and uses them for evaluation instead of scanning raw events for every check.

### Alternatives considered
- Re-scanning the full events table for each evaluation was explicitly described as the less scalable approach.
- A more complex stream-processing or materialized-aggregation architecture was not introduced in this repository.

### Consequences
- Evaluation becomes cheaper for repeated checks over a sliding window.
- The design adds a small amount of bookkeeping during ingestion to maintain the aggregate buckets.
- The system still keeps raw events for auditability and listing, while using the aggregate table for hot-path evaluation.

## 5. Why synchronous evaluation

### Context
The current API accepts an event and immediately evaluates rules in the same request flow.

### Decision
The system performs rule evaluation synchronously in the request handling path after ingesting an event.

### Alternatives considered
- An asynchronous queue-based pipeline is not present in the codebase.
- A background worker model was not implemented in the current design.

### Consequences
- The request path is simple and easy to reason about for an MVP.
- The system is tightly coupled to request latency and the capacity of the application process.
- Burst traffic and higher load can directly affect the caller experience, which is also reflected in the project status notes.

## 6. Why PostgreSQL

### Context
The repository needs a persistent store for rules, events, alerts, notifications, and aggregated counters, and the README explicitly identifies PostgreSQL as the backing database.

### Decision
The project uses PostgreSQL as the source of truth for domain data and schema initialization.

### Alternatives considered
- In-memory persistence or a simpler file-based store was not adopted.
- No other database engine is implemented in the repository.

### Consequences
- The system gains a durable relational store for rules, alerts, and notifications.
- The schema is explicit and can be initialized automatically at startup.
- The application design is shaped around SQL access patterns and relational data modeling.

## 7. Why a simple layered service structure

### Context
The project is intentionally presented as a small, readable backend with controllers, services, models, and evaluation logic.

### Decision
The code is organized into controller and service classes with a clear separation between HTTP handling, business logic, and data access.

### Alternatives considered
- A more elaborate domain-driven or framework-heavy architecture was not introduced.
- A single monolithic class structure was avoided in favor of modest separation.

### Consequences
- The codebase is easier to understand and extend for a learning-oriented project.
- The architecture remains intentionally lightweight and approachable.
- It is well suited to an MVP rather than a large distributed system.


# 8. Hybrid Event Counting

## Status

Accepted

## Context

Threshold evaluation originally used COUNT(*) over raw events.

Load testing showed repeated range-count queries became the primary bottleneck.

A minute-level aggregation table (`event_counts`) was introduced.

However, aggregating by minute caused false alerts after resolving an alert mid-minute because events before the resolution boundary were still included.

## Decision

Implement a hybrid counting strategy:

- Use pre-aggregated buckets for complete minutes.
- Use an exact COUNT(*) query for the partial boundary minute.

## Consequences

- Correct alert behavior after resolution.
- Maintains the performance benefits of aggregation.
- Reads O(window_minutes) bucket rows plus at most one minute of raw events.