# StockPilot Milestone 10 verification

**PARTIALLY COMPLETE.** Hosted verification requires a reviewed push and an approved Render environment with SMTP access.

Work is on `feature/milestone-10`, branched from the checked-out Milestone 9 commit `f5df455`. The deployment guide covers Render web service, static site, managed PostgreSQL, SMTP, rollback, and the AWS alternative. There are no deployed URLs available for verification.

| Check | Status | Result |
| --- | --- | --- |
| Maven clean verify | PASS | 145 tests passed on Windows and again in the Java 21 Linux container. Both runs had zero failures, errors, and skips. |
| JaCoCo | PASS | 989/1,069 lines (92.52%) and 292/363 branches (80.44%). The existing 80% line gate passed. |
| PIT | PASS | 455/546 detected (83.33%) against the existing 60% gate. PIT reported 453 direct kills, two timeouts counted as detections, 52 survivors, 39 uncovered mutations, and zero run errors. |
| TypeScript, ESLint, and Vite build | PASS | The production bundle excludes the dev-only localhost fallback. A separate build embedded a reserved example HTTPS API origin. Vite reported a 628 kB minified JS chunk. |
| Vitest | PASS | 24 regular tests passed. The opt-in integration test passed separately with all three roles against Compose. |
| Playwright regression | PASS | All four Chromium tests passed on the final rerun, including roles, worker recovery, SSE reconnect, email retry, and CSV. The initial run timed out during a login click. |
| GitHub Actions definition | PASS | Local actionlint 1.7.12 validation passed. |
| GitHub-hosted CI and PIT | NOT RUN | The workflows are local changes. Running on GitHub requires a reviewed push. |
| SonarQube | BLOCKED | Requires a reachable HTTPS SonarQube server, project key, and analysis token. |
| Docker builds and Compose validation | PASS | Java 21 backend and Node 22/Nginx frontend built. Both runtime containers use non-root users. All four services passed their health checks. |
| Compose browser integration | PASS | Confirmed JWT protection, SPA route refresh, automatic IN/OUT processing, SSE-driven inventory change, CSV, and email capture in Mailpit. |
| Local production profile | PASS | Verified environment-driven port, validated database schema, health, JWT enforcement, exact-origin CORS, and the first authenticated SSE frame on loopback. |
| Performance | PASS | Seeded 120,000 movements. Full authenticated CSV returned 14,854,502 bytes and improved from 3.44 s to 2.73 s. Query plans and timings are recorded in the performance report. |
| Render application, database TLS, deployed SSE, and external SMTP | BLOCKED | No authorized Render service or deployed URLs, managed database, or external SMTP credentials were available. |

The local checkout contains benchmark data and run logs in `target/milestone-10`. Maven writes the JaCoCo report to `target/site/jacoco`, and PIT writes its reports to `target/pit-reports`. These directories contain generated verification results and are ignored by Git.

## Files and reading order

1. Start with [deployment.md](deployment.md). The [root README](../README.md) and [frontend README](../frontend/README.md) link the new workflow to local development.
2. Read [ci.yml](../.github/workflows/ci.yml) and [quality.yml](../.github/workflows/quality.yml) for the main-branch and pull-request checks, reports, manual mutation gate, and optional SonarQube scan.
3. Read [compose.demo.yml](../compose.demo.yml) and [.env.example](../.env.example) for ports, the dedicated database volume, startup order, and required environment variables. The root [.gitignore](../.gitignore) excludes local environment files.
4. Read the [backend Dockerfile](../Dockerfile), its [build-context rules](../.dockerignore), the [frontend Dockerfile](../frontend/Dockerfile), its [build-context rules](../frontend/.dockerignore), and [nginx.conf](../frontend/nginx.conf). These cover build stages, runtime users, health checks, the SPA fallback, and unbuffered API proxying.
5. Compare [application.properties](../src/main/resources/application.properties), [application-prod.properties](../src/main/resources/application-prod.properties), and the [frontend API client](../frontend/src/api/client.ts) to see how the deployment settings map to the application.
6. Read [performance.md](performance.md), then [seed.sql](../scripts/performance/seed.sql), [plans.sql](../scripts/performance/plans.sql), [measure.mjs](../scripts/performance/measure.mjs), and [MovementCsv.java](../src/main/java/com/growfin/stockpilot/movement/MovementCsv.java). They cover the isolated workload and the timestamp range that lets the existing index skip newer records.

## Windows PowerShell verification

- [Container builds, Compose startup and health, Maven/JaCoCo/PIT, frontend checks, and actionlint](deployment.md#verify-locally-with-powershell)
- [Performance database, benchmark, and query plans](performance.md#reproduce-in-windows-powershell)
- [Browser regression setup and commands](milestone-9.md#run-the-checks-in-windows-powershell)
- [Render setup, hosted verification, and rollback](deployment.md#render-setup)
