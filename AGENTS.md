# AGENTS.md

# Project

This project is evolving into a production-inspired Real-Time Event-Driven Notification Platform.

The goal is to demonstrate backend engineering skills expected from an SDE working on distributed systems.

The system ingests high-volume business events, evaluates configurable rules, generates notifications, and delivers them through multiple channels.

The focus is on correctness, scalability, reliability, and maintainability rather than implementing features as quickly as possible.

---

# Tech Stack

Backend
- Java 21
- Javalin
- PostgreSQL
- Gradle

Frontend
- React
- Vite

Infrastructure
- Docker
- Redis (cache)
- Swagger/OpenAPI

Future
- Kafka (or another message broker)
- WebSockets
- Prometheus
- Grafana

---

# Project Vision

The architecture should gradually evolve toward a production-grade event-driven system similar to those used at companies such as Stripe, Uber, Datadog, Adobe, or Amazon.

When suggesting improvements, prioritize:

- Event-driven architecture
- Asynchronous processing
- Scalability
- Reliability
- Observability
- Maintainability

Avoid unnecessary complexity unless it provides clear architectural value.

---

# Coding Principles

Always prefer

- Clean Architecture
- SOLID principles
- Small focused classes
- Thin controllers
- Rich service layer
- Repository pattern
- Constructor dependency injection

Avoid

- God classes
- Duplicate logic
- Premature optimization
- Unnecessary frameworks
- Large methods

---

# Performance Principles

Performance is an important goal.

Whenever changing code, consider

- Time complexity
- Database query complexity
- Network calls
- Memory usage
- Throughput
- Latency

Explain any performance tradeoffs.

---

# Reliability Principles

Whenever implementing new functionality, think about

- Idempotency
- Retries
- Duplicate events
- Ordering
- Race conditions
- Transactions
- Failure recovery

Mention any reliability concerns before implementation.

---

# AI Behaviour

Before implementing medium or large changes

1. Explain the problem.
2. Explain the proposed design.
3. Explain tradeoffs.
4. Mention possible alternatives.
5. Then implement.

When reviewing code

- Explain WHY a change is recommended.
- Explain performance implications.
- Explain scalability implications.
- Explain database implications.
- Explain concurrency implications.
- Suggest improvements without overengineering.

Assume the developer wants to learn backend engineering rather than simply receive code.

---

# Existing Project Constraints

These limitations are currently intentional.

Do not automatically replace them unless explicitly requested.

- Synchronous event ingestion
- No Kafka
- No authentication
- Mock notification delivery
- Single instance deployment
- Limited observability

Treat these as roadmap items rather than bugs.

---

# Future Direction

The preferred evolution of this project is

HTTP Ingestion
        ↓
Event Bus
        ↓
Rule Evaluation
        ↓
Notification Events
        ↓
Channel Dispatchers

Supported notification channels may include

- Email
- Slack
- WebSocket
- SMS
- Webhooks

---

# Engineering Standards

Whenever possible

- Write production-quality code.
- Add meaningful comments only when necessary.
- Keep methods small.
- Prefer readability.
- Keep public APIs consistent.
- Write tests for new business logic.
- Avoid breaking existing functionality.

Always leave the codebase cleaner than you found it.