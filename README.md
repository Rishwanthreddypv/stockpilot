# StockPilot

**Inventory management, asynchronous stock processing, and low-stock notifications.**

StockPilot is a full-stack warehouse inventory application built with **Spring Boot, React, TypeScript, and PostgreSQL**. It supports role-based access, item management, auditable stock movements, a durable database-backed job queue, low-stock alert episodes, email notification retries, live UI updates, and movement-history reporting.

> **Project focus:** Reliable inventory changes under concurrent requests. Stock movements are accepted as pending work, processed by a background worker, and committed atomically so duplicate requests and simultaneous updates do not corrupt stock balances.

## Live application

- **Frontend:** https://stockpilot-frontend-o9ux.onrender.com/login
- **Backend health:** https://stockpilot-backend-z916.onrender.com/actuator/health
- **Repository:** https://github.com/Rishwanthreddypv/stockpilot

The deployed services may take time to wake up on Render's free tier. A successful health response reports `{"status":"UP"}`. The public frontend still requires valid user credentials for protected actions.

## Features

| Area | Capabilities |
| --- | --- |
| Authentication | JWT Bearer authentication, BCrypt password hashes, ADMIN / MANAGER / STAFF authorization |
| Inventory | Create, edit, delete, search by SKU/name, low-stock filtering, pagination |
| Movements | IN, OUT, manager-authorized ADJUSTMENT, history, status tracking, idempotent submission |
| Processing | PostgreSQL-backed jobs, asynchronous worker, claim leases, retries, crash recovery |
| Stock integrity | Transactions, pessimistic row locks, `FOR UPDATE SKIP LOCKED`, insufficient-stock checks |
| Alerts | Low-stock episodes, alert history, retry failed email delivery, audit information |
| Reporting | Movement-history filters by item, type, status, date, and employee ID; CSV export |
| Live UI | Authenticated Server-Sent Events (SSE) with React Query refresh and REST fallback |
| Quality | JUnit, Mockito, integration tests, JaCoCo, PIT, Vitest, Playwright, GitHub Actions, SonarQube Cloud |

### Role permissions

| Action | ADMIN | MANAGER | STAFF |
| --- | :---: | :---: | :---: |
| View inventory and movement history | ✓ | ✓ | ✓ |
| Create, edit, or delete inventory items | ✓ | — | — |
| Submit IN and OUT movements | ✓ | ✓ | ✓ |
| Submit ADJUSTMENT movements | — | ✓ | — |
| View alerts and retry failed notifications | ✓ | ✓ | — |
| Create and manage employee accounts | ✓ | — | — |

Authorization is enforced on the backend; hiding a control in React is not a security boundary. In particular, **all `/api/users` endpoints are ADMIN-only**.

## Technology stack

- **Backend:** Java 21, Spring Boot 4.2.1, Spring Security, Spring Data JPA / Hibernate, Maven
- **Database:** PostgreSQL, including row locking and database-backed job persistence
- **Frontend:** React, TypeScript, Vite, Mantine, TanStack Query, React Router
- **Email:** Spring Mail / SMTP for local development; HTTP-based Mailpit delivery in the Render `prod` profile
- **Testing and delivery:** JUnit 5, Mockito, MockMvc, JaCoCo, PIT, Vitest, Playwright, GitHub Actions, SonarQube Cloud, Render

## Architecture

```text
React + TypeScript (Vite, Mantine, TanStack Query)
      │ JWT-authenticated REST + fetch-based SSE
      ▼
Spring Boot API (authentication, role checks, validation)
      ├── Items / Users / Movements / Alerts / Reporting
      ├── PostgreSQL (items, movements, jobs, alerts, users)
      └── Scheduled background worker
             ├── PROCESS_MOVEMENT → validate stock → commit balance + movement + job
             └── SEND_ALERT       → deliver email → record delivery status

After database commits, SSE events signal the frontend to refetch current REST data.
```

### Stock movement lifecycle

1. An authenticated user submits `POST /api/movements` with an `Idempotency-Key`.
2. The service creates a **PENDING** movement and durable `PROCESS_MOVEMENT` job in PostgreSQL; **confirmed stock does not change on submission**.
3. The worker claims eligible jobs using `FOR UPDATE SKIP LOCKED` and a bounded lease.
4. In a separate transaction, processing locks the job, movement, and item; verifies claim ownership and available stock; updates records atomically.
5. The movement becomes **COMPLETED** or **FAILED**. Unexpected technical failures can be retried; expired leases are recovered by later polling cycles.
6. Entering a new low-stock episode creates an alert and queues separate email delivery work. Email failure **does not roll back** a successful stock movement.

`PENDING → PROCESSING → COMPLETED / FAILED` represents the movement lifecycle. Replaying the same request with the same idempotency key returns the existing movement rather than deducting/adding stock twice. Reusing that key with different request content produces a conflict.

**Low stock** means `onHand < reorderLevel` (equality is *not* low stock). Alert episodes avoid generating a new alert for every further movement while the item remains below its threshold.

## Prerequisites

- JDK **21** and Maven (or the included Maven wrapper)
- Node.js and npm (use a version compatible with the frontend's `package.json`)
- PostgreSQL
- Docker Desktop if you want local Mailpit email capture

The examples below use **Windows PowerShell** and the project's established local ports. Change them to suit your environment.

## Run locally

### 1. Database and backend

Create a local PostgreSQL database called `stockpilot_db`. The example connection uses `localhost:5433`, user `postgres`.

```powershell
# Run from the repository root
cd C:\Users\rishw\Downloads\stockpilot

# Supply the password only in the current terminal session
$dbPassword = Read-Host 'PostgreSQL password' -AsSecureString
$env:DB_PASSWORD = [pscredential]::new('postgres', $dbPassword).GetNetworkCredential().Password

# Generate a cryptographically random Base64 JWT secret (32 bytes)
$key = New-Object byte[] 32
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($key)
$rng.Dispose()
$env:STOCKPILOT_JWT_SECRET = [Convert]::ToBase64String($key)

# Only for creating the first ADMIN account on a fresh database
$env:STOCKPILOT_ADMIN_ENABLED = 'true'
$env:STOCKPILOT_ADMIN_NAME = Read-Host 'Initial admin name'
$env:STOCKPILOT_ADMIN_EMAIL = Read-Host 'Initial admin email'
$adminPassword = Read-Host 'Initial admin password' -AsSecureString
$env:STOCKPILOT_ADMIN_PASSWORD = [pscredential]::new('admin', $adminPassword).GetNetworkCredential().Password

.\mvnw.cmd spring-boot:run
```

If you already have an ADMIN account, **do not bootstrap another**. Keep the JWT key stable for the same deployment rather than regenerating it each restart. After initial setup, disable bootstrap and clear bootstrap credentials from your environment. Never commit secrets to Git.

The backend normally serves at **http://localhost:8082**, with health at **http://localhost:8082/actuator/health**. Override your connection settings with `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and `DB_PASSWORD` as appropriate.

### 2. Start Mailpit (optional, for local email testing)

The actual SMTP **host port** depends on how you launched Mailpit:

| Mailpit setup | SMTP from Windows | Web inbox |
| --- | --- | --- |
| Project Docker Compose service | `localhost:1025` | http://localhost:8025 |
| Existing StockPilot E2E container (`stockpilot-m10-e2e-mailpit`) | `127.0.0.1:11026` | http://localhost:18026 |

For the project Compose service:

```powershell
docker compose up -d mailpit
```

For the existing E2E container instead:

```powershell
docker start stockpilot-m10-e2e-mailpit
Test-NetConnection 127.0.0.1 -Port 11026
```

When starting Spring Boot **on Windows** against the E2E container, set these **before** running Maven:

```powershell
$env:SPRING_MAIL_HOST = '127.0.0.1'
$env:SPRING_MAIL_PORT = '11026'
```

Do not confuse Docker's internal port `1025` with the mapped Windows host port `11026`. The Render production notifier follows a separate HTTP path and is not required for local demonstrations.

### 3. Frontend

```powershell
cd frontend
npm install
npm run dev
```

Open **http://localhost:5173**. Configure `VITE_API_BASE_URL` if your backend is not at the frontend's expected API address. Log in with your ADMIN account, then create MANAGER and STAFF accounts as needed.

## Main API endpoints

All endpoints except login and health require a valid Bearer JWT. Permissions apply as shown above.

| Method | Endpoint | Purpose |
| --- | --- | --- |
| `POST` | `/api/auth/login` | Authenticate and obtain a JWT |
| `GET` | `/actuator/health` | Health status |
| `GET`, `POST` | `/api/items` | Search/list or create items |
| `GET`, `PUT`, `DELETE` | `/api/items/{id}` | Item details, update, delete |
| `GET`, `POST` | `/api/movements` | Movement history or idempotent submission |
| `GET` | `/api/movements/{id}` | Movement status/details |
| `GET` | `/api/alerts` | Filtered alert history |
| `GET` | `/api/events/stream` | Authenticated SSE updates |
| `GET`, `POST` | `/api/users` | List or create employees (ADMIN) |
| `GET`, `PUT` | `/api/users/{id}` | View or update employee (ADMIN) |

The application also exposes movement CSV export and alert retry operations. For their exact paths and request formats, consult the source controllers and the milestone guides rather than assuming routes from this overview.

### API examples

```http
POST /api/auth/login
Content-Type: application/json

{"email":"admin@example.com","password":"<your-password>"}
```

```http
POST /api/movements
Authorization: Bearer <accessToken>
Idempotency-Key: demo-in-001
Content-Type: application/json

{"itemId":1,"type":"IN","quantity":10,"reference":"PO-1001"}
```

A new movement returns `201 Created`, initially as `PENDING`, along with a `Location` header. Poll its detail URL to observe the terminal status. Item listings accept `search`, `lowOnly`, `page`, and `size`; movement history supports `itemId`, `type`, `status`, `dateFrom`, `dateTo`, and `createdBy`.

## Large-dataset local testing

The `database/local-seed/` directory contains **local-only** scripts and documentation for generating and inspecting **120,000 additional inventory items** with reproducible SKUs and illustrative, recognizable product names. It is intended for pagination, search, and performance demonstrations.

Consult `database/local-seed/README.md` and the guard/verify scripts **before executing any seed SQL**. Confirm the target is your **local** database, not Render PostgreSQL. Committing seeding scripts to Git **does not automatically load** 120,000 items into production. Do not commit credential files, database backups, or real passwords.

## Testing and quality

```powershell
# Backend tests and verification (requires correctly configured isolated test DB)
.\mvnw.cmd clean verify

# PIT mutation analysis — use JDK 21, matching CI
.\mvnw.cmd test-compile org.pitest:pitest-maven:1.31.1:mutationCoverage

# Frontend checks
cd frontend
npm run lint
npm run test
```

Review `frontend/package.json` for the project's exact type-check and Playwright scripts. Playwright also requires its browser dependencies and configured local services. PostgreSQL integration tests use a **separate disposable test database**; never point test schema creation/drop operations at the development or Render database.

- **JUnit / Mockito / integration tests:** Verify business behavior, API responses, authorization, transactionality, and concurrency.
- **JaCoCo:** Measures executed lines and branches.
- **PIT:** Introduces mutations into production code to assess whether tests detect changed behavior; the configured mutation threshold is **60%**.
- **Vitest / Playwright:** Verify React components and end-to-end user flows.
- **GitHub Actions / SonarQube Cloud:** Automate build checks and code-quality analysis.

PIT can be significantly slower than normal tests; a run is successful only when Maven completes and reports a passing build. See the project's quality and milestone documentation for report locations and historical metrics.

## Deployment and configuration

The frontend and backend are hosted separately on **Render**, with PostgreSQL hosted on Render as well. The repository's GitHub Actions workflows run CI, and services are configured for automatic deployment from `main` **after CI checks pass**. Inspect each service's Render Events if a deployment has not started.

**Important production safeguards:**

- Production Hibernate uses `ddl-auto=validate`: schema changes must be applied intentionally **before** deploying code that requires them. For example, a new alert field required `low_stock_alerts.initiator_email VARCHAR(254)`.
- Do not switch production to `ddl-auto=update` as an ad hoc fix.
- Keep JWT secrets, database passwords, email credentials, and API tokens in environment settings, never in the repository.
- The production email notification path uses an HTTP notifier. Local Mailpit and any development tunnel are **not** guaranteed to remain available when the developer's computer is off.
- Render Free services can sleep when idle; a sleeping backend does not continuously run scheduled background jobs.
- Local seed scripts and local PostgreSQL records are **not** deployed data migrations.

For detailed deployment and design notes, see [the deployment guide](docs/deployment.md), [Milestone 9](docs/milestone-9.md), [Milestone 10](docs/milestone-10.md), and [the performance report](docs/performance.md).

## Engineering decisions

- **PostgreSQL-backed queue instead of a separate message broker:** Fewer moving parts for this capstone while retaining durable jobs, leases, and recovery.
- **Idempotency keys and a unique database constraint:** Protect against duplicate user submissions, retries, and network replay.
- **Pessimistic item-row locking:** Prevent lost stock updates when multiple workers handle the same item.
- **Separated claim and processing transactions:** Keep queue claiming brief and validate ownership again before changing stock.
- **Independent email jobs:** An SMTP or HTTP delivery failure cannot roll back an already-committed inventory movement.
- **SSE as a notification signal, REST as source of truth:** The frontend refetches authoritative data and tolerates missed events.

## Known limitations and future work

Email delivery is **at least once** across certain crash windows, so a retry can occasionally produce a duplicate message. SSE has no durable event replay. The current system supports email notifications; Slack integration, refresh tokens, MFA, and self-service password reset are deferred. Versioned database migrations and production-grade secret/network management are logical next improvements.

## Documentation

- [Frontend guide](frontend/README.md)
- [Deployment guide](docs/deployment.md)
- [Milestone 9 details](docs/milestone-9.md)
- [Milestone 10 verification](docs/milestone-10.md)
- [Performance and query plans](docs/performance.md)
- [AI-assisted development log](AI_LOG.md) 

---

**StockPilot** — A Growfin internship capstone demonstrating reliable full-stack engineering, asynchronous processing, concurrency safety, automated testing, and deployment.
