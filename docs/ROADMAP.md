# Roadmap — Real-Time Event-Driven Notification Platform

This roadmap turns the current alerting MVP into a production-grade, event-driven notification platform aligned with the project guidance in AGENTS.md. It is structured as a sequence of milestones that progressively improve scalability, reliability, observability, and maintainability without introducing unnecessary complexity.

## Milestone 1 — Harden the current MVP foundation

- Objective: Stabilize the existing rules, event ingestion, alert lifecycle, and notification flow so the system is easier to evolve.
- Why it matters: The current codebase already implements the core workflow, but it still relies on synchronous processing and simple persistence. A stable foundation is required before introducing distributed components.
- Expected learning outcome: Stronger understanding of request handling, persistence boundaries, lifecycle state transitions, and operational tradeoffs in a small backend service.
- Resume impact: Demonstrates that the project can move from a prototype to a disciplined, maintainable backend service.
- Estimated difficulty: Medium
- Dependencies: Existing Java/Javalin backend, PostgreSQL schema, current frontend pages
- Completion status: In progress / partially complete

### Scope
- Improve request validation and error handling.
- Clarify lifecycle semantics for alerts and notifications.
- Document operational behavior and configuration expectations.
- Add basic test coverage around core business logic.

## Milestone 2 — Improve correctness and reliability

- Objective: Make the platform resilient to duplicate events, retries, and transient failures.
- Why it matters: The current system is vulnerable to double-counting and inconsistent behavior under retry conditions. Reliability is a key requirement for any production-grade event platform.
- Expected learning outcome: Practical experience with idempotency, retry semantics, transaction boundaries, duplicate-event handling, and failure recovery.
- Resume impact: Highlights the ability to design for fault tolerance rather than optimistic success.
- Estimated difficulty: Medium
- Dependencies: Milestone 1
- Completion status: Not started

### Scope
- Introduce an event idempotency strategy.
- Add client- or server-generated deduplication keys.
- Ensure retries do not create duplicate alerts or notifications.
- Strengthen transaction handling around event ingestion and tally updates.

## Milestone 3 — Decouple ingestion from evaluation

- Objective: Move from synchronous inline evaluation to an asynchronous event pipeline.
- Why it matters: The current synchronous path makes the system sensitive to burst traffic and increases tail latency. A decoupled workflow is essential for scalability.
- Expected learning outcome: Experience designing buffered pipelines, producer/consumer patterns, and asynchronous processing in a distributed-style architecture.
- Resume impact: Signals readiness to work on real-world event-driven systems rather than simple request-response services.
- Estimated difficulty: High
- Dependencies: Milestone 2
- Completion status: Not started

### Scope
- Introduce a message broker such as Kafka or another durable queue.
- Separate event ingestion from rule evaluation and notification handling.
- Build a clear contract between producers and consumers.
- Preserve ordering and delivery guarantees where appropriate.

## Milestone 4 — Introduce a real-time notification delivery layer

- Objective: Expand notifications beyond persistence and log output to real delivery channels.
- Why it matters: The current implementation stores notifications but does not yet deliver them through external channels. A notification platform needs real transport mechanisms.
- Expected learning outcome: Understanding of outbound integration design, channel abstraction, retries, and delivery state tracking.
- Resume impact: Shows the ability to evolve a backend into a multi-channel notification system.
- Estimated difficulty: Medium
- Dependencies: Milestone 3
- Completion status: Not started

### Scope
- Support multiple channels such as email, Slack, webhooks, or WebSockets.
- Model delivery status per notification attempt.
- Introduce retries and failure handling for channel dispatch.
- Keep channel-specific logic behind a clean interface.

## Milestone 5 — Build observability and operational readiness

- Objective: Make the platform observable in production-like conditions.
- Why it matters: The current system has limited observability, which weakens debugging, capacity planning, and incident response. Production systems require metrics, logs, and traces by default.
- Expected learning outcome: Hands-on experience with monitoring, structured logs, metrics collection, alerting, and performance diagnostics.
- Resume impact: Demonstrates readiness for real production operations and incident management.
- Estimated difficulty: Medium
- Dependencies: Milestones 3 and 4
- Completion status: Not started

### Scope
- Add structured logging and correlation IDs.
- Expose operational metrics through Prometheus-style instrumentation.
- Integrate Grafana-style dashboard views or equivalent monitoring surfaces.
- Add health, readiness, and dependency checks.

## Milestone 6 — Improve scalability and cost efficiency

- Objective: Ensure the platform can handle high event volume while staying maintainable.
- Why it matters: The current benchmark results show that evaluation cost becomes a bottleneck under heavy traffic. Scaling should be addressed with architecture, not just more hardware.
- Expected learning outcome: Better understanding of throughput limits, hot-path optimization, data model design, and horizontal scaling tradeoffs.
- Resume impact: Shows ability to reason about performance bottlenecks and scale systems intentionally.
- Estimated difficulty: High
- Dependencies: Milestones 3 and 5
- Completion status: Not started

### Scope
- Evaluate whether additional aggregation layers or materialized views are needed.
- Improve queue and worker throughput.
- Revisit storage and retention strategy for high-volume event data.
- Introduce horizontal scaling considerations for stateless and stateful components.

## Milestone 7 — Add security and platform hardening

- Objective: Prepare the platform for broader use beyond local development.
- Why it matters: The current system lacks authentication, rate limiting, and stronger deployment safeguards. These are core requirements for a production-grade platform.
- Expected learning outcome: Familiarity with common service-hardening concerns, including access control, request throttling, and secure configuration.
- Resume impact: Demonstrates that the system can be treated as a secure service rather than a demo API.
- Estimated difficulty: Medium
- Dependencies: Milestones 3 and 5
- Completion status: Not started

### Scope
- Add authentication and authorization.
- Introduce API rate limiting and request validation.
- Lock down CORS and sensitive configuration handling.
- Harden deployment configuration and secrets management.

## Milestone 8 — Evolve toward a multi-service platform

- Objective: Transition from a single-service prototype to a distributed platform architecture.
- Why it matters: The long-term vision is an event-driven system that can scale independently across ingestion, rule evaluation, and notification delivery.
- Expected learning outcome: Experience designing multi-service boundaries, service contracts, deployment topology, and operational ownership.
- Resume impact: Strongly positions the project as a serious distributed-systems implementation.
- Estimated difficulty: High
- Dependencies: All prior milestones
- Completion status: Planned

### Scope
- Split responsibilities across services where appropriate.
- Introduce shared contracts for event ingestion and notification dispatch.
- Add deployment and infrastructure improvements around containers and environment separation.
- Continue to preserve maintainability and clarity as complexity grows.

## Suggested execution order

1. Stabilize and test the existing MVP.
2. Improve correctness and reliability.
3. Introduce asynchronous processing.
4. Add real notification channels.
5. Build observability and production readiness.
6. Scale and harden the platform.
7. Evolve into a multi-service architecture.
