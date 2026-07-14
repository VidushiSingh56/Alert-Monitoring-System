# Alert Monitoring

A mini alerting system (a small "Datadog-style" service). It ingests events,
evaluates rules, and opens alerts when an event type **exceeds** a rule's
threshold within a time window. Alerts have a lifecycle (open → acknowledge →
resolve) and each opened alert produces a notification.

- **Backend** — Java + [Javalin](https://javalin.io/) REST API, PostgreSQL storage. Runs on **http://localhost:7070**
- **Frontend** — React + Vite dashboard. Runs on **http://localhost:5173**

---

## Prerequisites

| Tool | Version used | Notes |
|------|--------------|-------|
| JDK | 17+ | Backend targets Java 17 bytecode. |
| Gradle | via `./gradlew` | The wrapper is committed — no separate install needed. |
| Node + npm | Node 20+/24 | For the frontend. |
| PostgreSQL | 14+ | Running locally on port 5432. |

---

## One-time setup

### 1. Create the database role and database

The backend connects as role `alerting_user` to a database named `alerting`.
Create them once (local Postgres uses trust auth, so no password is needed):

```bash
psql -d postgres -c "CREATE ROLE alerting_user LOGIN;"
psql -d postgres -c "CREATE DATABASE alerting OWNER alerting_user;"
```

The schema (tables, indexes) is created **automatically** on backend startup —
nothing else to run.

### 2. Install frontend dependencies

```bash
cd frontend
npm install
```

---

## Running the application

The backend and frontend are **two separate servers**. Start each in its own
terminal.

### Terminal 1 — backend (port 7070)

```bash
cd alertMonitoring
./gradlew run
```

Wait for Javalin to log that it has started. The API is now at
`http://localhost:7070` (and Swagger UI at `http://localhost:7070/swagger`).

### Terminal 2 — frontend (port 5173)

```bash
cd alertMonitoring/frontend
npm run dev
```

Then open **http://localhost:5173** in your browser.

---

## Stopping the servers

Press **Ctrl+C** in each terminal. If a server was started in the background,
stop it by its port instead:

```bash
lsof -tiTCP:7070,5173 -sTCP:LISTEN | xargs kill
```

---

## Configuration

The backend reads these environment variables (defaults shown):

| Variable | Default | Purpose |
|----------|---------|---------|
| `DB_URL` | `jdbc:postgresql://localhost:5432/alerting` | JDBC connection URL |
| `DB_USER` | `alerting_user` | Database role |
| `DB_PASSWORD` | *(empty)* | Database password |

The frontend reads `VITE_API_BASE` (default `http://localhost:7070`) for the
backend URL.

---

## API overview

| Method | Path | Purpose |
|--------|------|---------|
| GET | `/health` | Liveness check |
| POST | `/rules` | Create a rule |
| GET | `/rules` | List active rules (`?includeInactive=true` for all) |
| GET | `/rules/{id}` | Get one rule |
| PUT | `/rules/{id}` | Update a rule (partial) |
| DELETE | `/rules/{id}` | Soft-delete (sets `is_active=false`) |
| POST | `/events` | Ingest an event → triggers evaluation |
| GET | `/events` | List events (`?eventType=`, `?limit=`) |
| GET | `/alerts` | List alerts (`?status=`, `?severity=`) |
| GET | `/alerts/{id}` | Get one alert |
| PATCH | `/alerts/{id}/acknowledge` | OPEN → ACK |
| PATCH | `/alerts/{id}/resolve` | → RESOLVED |
| GET | `/notifications` | List notifications |
| GET | `/dashboard` | Summary metrics |
| GET | `/internal/cache` | Rule cache metrics (internal/diagnostic) |

Interactive docs: **http://localhost:7070/swagger**

---

## How alerting works

- A **rule** matches an `eventType` and fires when the event count **exceeds**
  the `threshold` within `windowMinutes` (e.g. threshold 3 → fires at 4+ events).
- Only **one OPEN alert per rule** exists at a time (no duplicates).
- Events are "spent" once they trigger an alert: **resolving an alert fully
  resets the counter** for that rule, so only events occurring *after* the
  resolution count toward the next alert.
- Each opened alert creates a **notification**; the dashboard's snackbar pops
  when a new one arrives.

---

## Rule cache architecture

Active rules are held in memory and indexed by event type, so the evaluation hot
path never touches the database. The index is an **immutable snapshot** published
through a `volatile` reference, making reads lock-free; rule changes serialize on a
single write lock, rebuild the index, and atomically swap in the new snapshot.

```mermaid
flowchart TD
    A["POST /events"] --> B[RuleEngine]
    B --> C["RuleCache.getActiveByEventType()"]
    C -->|lock-free read| D["Immutable Snapshot<br/>(volatile Map)"]
    E["RuleService create / update / delete"] -->|write-through under writeLock| F["rebuildIndex()"]
    F -->|atomic publish| D
```

```
                   POST /events
                        │
                        ▼
                  RuleEngine
                        │
                        ▼
          RuleCache.getActiveByEventType()
                        │
                        ▼
      Immutable Snapshot (volatile Map)        ◀── lock-free reads
                        ▲
                        │
      RuleService create/update/delete         ──▶ write-through (under writeLock)
                        │
                        ▼
                  rebuildIndex()
```

- **Startup:** `RuleService.loadCache()` loads all active rules from the DB.
- **Reads:** every event reads the `volatile` snapshot — no locks, no DB query.
- **Writes:** create/update/delete update the DB (source of truth) then the cache,
  serialized on `writeLock`, and rebuild + publish a fresh immutable snapshot.
- **Metrics:** `GET /internal/cache` exposes `activeRules`, `eventTypes`, `reads`,
  `writes`, `rebuilds`, and `lastRebuild`.

---

## Frontend pages

| Page | What it does |
|------|--------------|
| **Dashboard** | Metric cards (open/resolved alerts, active rules, events last hour) |
| **Rules** | Create, list, and disable rules |
| **Event Simulator** | Send test events and view recent ones |
| **Alerts** | Filter, acknowledge, and resolve alerts |
| **Notifications** | Live feed of generated notifications |

---

## Project structure

```
alertMonitoring/
├── build.gradle, settings.gradle, gradlew       # backend build
├── src/main/java/com/alerting/                   # backend source
│   ├── App.java                                  # Javalin bootstrap + routes
│   ├── config/Db.java                            # connection pool + schema bootstrap
│   ├── model/                                    # Rule, Event, Alert, Notification
│   ├── rule/  event/  alert/                      # controllers + services
│   ├── evaluation/RuleEngine.java                # rule evaluation
│   ├── notification/  dashboard/                  # notifications + metrics
│   └── resources/schema.sql                      # DB schema (auto-applied)
└── frontend/                                     # React + Vite app
    └── src/{api.js, App.jsx, pages/, Toast.jsx}
```

## Additional documentation

For architecture context, current status, roadmap, API reference, and ongoing implementation notes, see:

- [docs/ARCHITECTURE.md](ARCHITECTURE.md)
- [docs/PROJECT_STATUS.md](PROJECT_STATUS.md)
- [docs/ROADMAP.md](ROADMAP.md)
- [docs/DECISIONS.md](DECISIONS.md)
- [docs/API.md](API.md)
- [docs/LOAD_TEST_RESULTS.md](LOAD_TEST_RESULTS.md)
- [docs/CURRENT_TASK.md](CURRENT_TASK.md)
