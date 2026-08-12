# Current Task

## Objective

Deploy the Alert Monitoring Platform to a hosted environment so it can be reached outside the local development machine.

The **final deployment strategy** has been decided:

- **LOCAL** — Docker Compose running the existing multi-container setup: React/Vite + Nginx frontend container → Java/Javalin backend container → local PostgreSQL container.
- **CLOUD** — Render hosts the frontend and backend as **Docker web services**; Neon PostgreSQL (free tier, pooled `-pooler` endpoint) provides the production database. Docker Compose remains the full local dev environment.

Explicitly **not** used: Oracle Cloud, VPS, Caddy, Cloudflare Tunnel, Vercel, Supabase, Kubernetes, Kafka, Redis, Terraform, paid domain, Render PostgreSQL. The prior Oracle/VPS plan is abandoned.

This task intentionally **defers** the remaining roadmap goals (Kafka-backed durable messaging, observability stack, auth, distributed architecture, and additional notification channels) to the future. None of those are being worked on now. This is a portfolio/resume deployment, not a production business system.

---

## Current State (What's Built)

The platform is feature-complete for the local MVP milestone set:

- **Backend** — Java 17 + Javalin REST API; async producer-consumer event pipeline (`LinkedBlockingQueue` + background `EventConsumer`); in-memory rule cache; hybrid event counting; database-enforced event idempotency; alert lifecycle (OPEN → ACKNOWLEDGED → RESOLVED); multi-channel notification delivery (always-on console + Slack when `SLACK_WEBHOOK_URL` set); schema-on-startup from `schema.sql`; Swagger/OpenAPI.
- **Frontend** — React + Vite dashboard (rules, events, alerts, notifications, simulator) built with `npm run build` → `dist/`, served by Nginx.
- **Tests** — 25 JUnit 5 tests passing; DB-backed tests gated on a live local PostgreSQL.
- **Simulator** — standalone Java load generator (development/benchmark tooling only; not required for deployment).

Deployment artifacts **do** now exist:

- Root `Dockerfile` (backend, multi-stage JDK 17 → JRE 17, `installDist`) and `.dockerignore`.
- `frontend/Dockerfile` (node → nginx multi-stage), `frontend/.dockerignore`, `frontend/nginx.conf` (local `/api` proxy), `frontend/nginx.prod.conf` (cloud static-only).
- `docker-compose.yml` (db + backend + frontend with health checks).
- `.env.example` (documented env variables, no values; `.env` is gitignored).

---

## Phase Progress

### Phase 0 — Repository/deployment readiness (DONE)

- Added `.env.example` (variable names only, no secrets).
- Replaced the placeholder local `.env` `POSTGRES_PASSWORD` with a real value (gitignored).
- Secret-hygiene sweep across full git history — clean (only known test/doc placeholders).
- Verified `.env` is ignored and untracked; `docker compose config` valid.
- No source or Dockerfile changes in this phase.

### Phase 1 — Render + Neon compatibility (DONE, code changes only — nothing deployed)

Implemented repository changes to make the existing Dockerized app deployable on Render with Neon, preserving local Compose behavior:

| File | Change | Why |
|------|--------|-----|
| `App.java` | `app.start(Config.envInt("PORT", 7070))` | Render supplies `PORT` (default 10000); local keeps 7070 when unset |
| `config/Db.java` | `setMaximumPoolSize(Config.envInt("DB_MAX_POOL_SIZE", 30))` | Pool stays 30 by default (adequate for Neon `max_connections`); env-var only for deployment flexibility |
| `frontend/Dockerfile` | `ARG NGINX_CONF=nginx.conf` + `COPY ${NGINX_CONF} ...` | Select server config at build time; local default unchanged |
| `frontend/nginx.prod.conf` | **New** — static SPA only, no `/api → backend:7070` proxy | Cloud nginx must not reference the Compose-only `backend` hostname |
| `.env.example` | Documented `PORT`, `DB_MAX_POOL_SIZE`, `DB_URL`/`DB_USER`/`DB_PASSWORD`, `VITE_API_BASE`, `NGINX_CONF` | Names only, no values |

Key facts confirmed:

- Backend binds `0.0.0.0` (Javalin default) and honors `PORT`. Verified by starting the image with `PORT=18081` → Jetty bound `0.0.0.0:18081`, `/health` returned UP.
- Cloud frontend is a separate Render service; the browser calls the Render backend directly. `VITE_API_BASE` is baked at build time — local Compose passes `/api`, Render passes `https://<backend>.onrender.com`.
- CORS: existing `anyHost()` is sufficient for the portfolio demo. Left as-is.
- Neon is standard PostgreSQL wire — existing PG JDBC dependency works unchanged (use `sslmode=require` in `DB_URL`).

### Phase 2 — Cloud deployment (NEXT, not started)

Create and wire the actual cloud resources (out of the current scope of completed work):

- **Neon**: create project + role; capture pooled connection string `jdbc:postgresql://<host>-pooler.<region>.neon.tech/<db>?sslmode=require`.
- **Render backend service** (Docker): Root Directory = repo root; Health Check Path `/health`; env `DB_URL`, `DB_USER`, `DB_PASSWORD`, `DB_MAX_POOL_SIZE=30`, `NOTIFICATION_DASHBOARD_URL=https://<frontend>.onrender.com`, optional `SLACK_WEBHOOK_URL`.
- **Render frontend service** (Docker): Root Directory = `frontend`; Dockerfile Path `./frontend/Dockerfile`; env `VITE_API_BASE=https://<backend>.onrender.com`, `NGINX_CONF=nginx.prod.conf`.
- Run a small functional smoke test from a separate machine. **No high-throughput load testing against cloud.**

Note: the containerization files and all Phase 0/1 changes are still **uncommitted** — they must be committed and pushed before Render can build from the repo.

---

## Current Limitations (relevant to deployment)

- **Schema-on-startup** — convenient for the first deploy but not migration-managed (Flyway/Liquibase remains a future hardening item). Works identically against Neon.
- **No authentication** — the API is publicly reachable once deployed; accepted for this portfolio/demo deployment and documented rather than solved.
- **In-memory queue** — a deployed instance still loses unpublished events on restart; Kafka remains the future fix.
- **Single instance** — no horizontal scaling yet.
- **Dev CORS** — permissive (`anyHost()`); acceptable for the demo, no change made.
- **Free-tier quirks** — Render free services sleep after inactivity (cold start) and Neon auto-suspends after idle; first request after idle may be slow.
- **Build-time bake** — `VITE_API_BASE` is baked into the frontend bundle; changing it requires a rebuild (and redeploy).

---

## Known Risks

- Secrets (`DB_PASSWORD`, `SLACK_WEBHOOK_URL`) must be provided via the host's secret/environment mechanism; never hardcode or commit them.
- The `VITE_API_BASE` value is baked in at frontend build time — the deployed backend URL must be known before building the frontend.
- Slack webhook delivery is at-least-once and can theoretically duplicate a message if a response is lost (persisted delivery state provides visibility and startup re-drive).
- DB-backed tests require a live PostgreSQL; CI/deployment pipelines must not run those tests against the production database.

---

## Out of Scope (Deferred to Future)

- Kafka-backed durable messaging (replaces `LinkedBlockingQueue`).
- Multiple consumer threads / horizontal scaling.
- Observability stack (Prometheus, Grafana, tracing, structured logging).
- Authentication & authorization, API rate limiting.
- Flyway/Liquibase migrations.
- Additional notification channels (ntfy, email, PagerDuty).
- Distributed / multi-region architecture.

---

## Progress Tracker

| Date | Update | Status |
|------|--------|--------|
| 2026-07-13 | Initial synchronous alerting system completed | ✅ |
| 2026-07-14 | Rule cache + hybrid event counting implemented | ✅ |
| 2026-07-15 | Resolve-boundary correctness fix | ✅ |
| 2026-07-16 | Event identity + database-enforced idempotency | ✅ |
| 2026-07-17 | Asynchronous producer-consumer processing | ✅ |
| 2026-08-10 | Multi-channel notification delivery (Slack + console) | ✅ |
| 2026-08-10 | Dashboard design updates | ✅ |
| 2026-08-11 | Deployment strategy finalized (Render + Neon) | ✅ |
| 2026-08-12 | **Phase 0** — deployment readiness (env, `.env.example`, secret hygiene) | ✅ |
| 2026-08-12 | **Phase 1** — Render + Neon compatibility (PORT, pool env, prod nginx, build-arg selection) | ✅ |
| Next | **Phase 2** — Neon + Render service creation and live smoke test | 🚧 Not Started |