# Milestone 9 verification guide

## Manual email retry

ADMIN and MANAGER can request a retry from Low-Stock Alerts. The API accepts only a FAILED EMAIL alert with no pending or processing delivery job. It returns 202 when the new job is queued, 404 for a missing alert, and 409 when delivery is ineligible. The retry preserves the alert snapshot, item balance, movement history, and old job. The new job's creation time and requesting authenticated employee ID are available in the job record.

The transaction takes a PostgreSQL write lock on the alert row. A simultaneous request sees the state committed by the first request and cannot enqueue a second active job. The worker gets its normal attempt budget on the new job. Alert updates flow to authorized SSE subscribers after commit. SMTP delivery is at-least-once. If SMTP accepts a message and the worker fails before marking it sent, another attempt can deliver it again.

## Movement audit and export

Movement History and its CSV export share item, type, status, employee ID, and date filters. Use the numeric employee ID from the Created by column. The filter does not require permission to read the employee directory. Dates include both selected calendar days in the backend clock's local time, using the same wall-clock timestamps already stored on movements. For example, a To date of February 10 ends just before February 11 at midnight.

Both endpoints sort newest first by creation time and ID. The export traverses all matching rows in batches of 500 using a read-only database snapshot. One item join supplies the same SKU as the list. The UTF-8 attachment escapes CSV delimiters and line breaks, doubles embedded quotes, and prefixes formula-like text with an apostrophe. Large exports stream from the backend but hold one read transaction and HTTP request open. The React download buffers the resulting file in browser memory.

## Run the checks in Windows PowerShell

Use Java 21 or later, Node as specified in the frontend package manifest, and a local PostgreSQL server. Create two disposable databases named stockpilot_test and stockpilot_e2e. The automated Java tests create and drop tables in stockpilot_test. The browser suite uses unique fixtures in stockpilot_e2e and does not depend on old data. Clear or recreate the disposable browser database between verification sessions if desired. Keep its bootstrap password consistent across reruns against the same database.

~~~powershell
$env:STOCKPILOT_TEST_DB_PORT = '5433'
$env:STOCKPILOT_TEST_DB_USER = 'postgres'
$env:STOCKPILOT_TEST_DB_PASSWORD = '<disposable database password>'
.\mvnw.cmd test
.\mvnw.cmd clean verify
.\mvnw.cmd org.pitest:pitest-maven:mutationCoverage
~~~

The test and mutation commands use the same test database. Run them sequentially. The JaCoCo HTML report is at `target/site/jacoco/index.html` and the XML report is in the same directory. JaCoCo measures executed lines and branches. The Maven gate uses the full backend's line count and requires 80%. [JaCoCo Maven documentation](https://www.jacoco.org/jacoco/trunk/doc/maven.html)

PIT writes HTML and XML under `target/pit-reports`. It changes compiled application code and checks which tests detect the changed behavior. The PIT gate requires a 60% mutation score. It uses one worker so the integration tests can create and drop their tables without colliding. [PIT Maven documentation](https://pitest.org/quickstart/maven/)

Verification used Java 27 with `JAVA_TOOL_OPTIONS=-Dnet.bytebuddy.experimental=true` for the Mockito test agent. The project compiles to Java 21.

For browser verification, run a dedicated loopback Mailpit process with Chaos enabled. The launch command below assumes the standalone Mailpit executable is in the current directory or on PATH. Port overrides are available through STOCKPILOT_E2E_SMTP_PORT and STOCKPILOT_E2E_MAILPIT_PORT.

~~~powershell
mailpit --listen 127.0.0.1:18025 --smtp 127.0.0.1:11025 --enable-chaos --disable-version-check
~~~

In a separate PowerShell window from the repository root, build the backend jar using clean verify as above, then run the following commands. Playwright starts and stops its own backend and frontend on loopback ports 18089 and 15179. The suite temporarily asks the test Mailpit to reject SMTP recipients, then restores the original settings. Use a dedicated Mailpit instance.

~~~powershell
$env:STOCKPILOT_E2E_DB_URL = 'jdbc:postgresql://127.0.0.1:5433/stockpilot_e2e'
$env:STOCKPILOT_E2E_DB_USER = 'postgres'
$env:STOCKPILOT_E2E_DB_PASSWORD = '<disposable database password>'
$env:STOCKPILOT_E2E_ADMIN_PASSWORD = '<disposable administrator password of at least 12 characters>'
Set-Location frontend
npm.cmd ci
npx.cmd playwright install chromium
npx.cmd tsc --noEmit
npm.cmd run lint
npm.cmd run build
npm.cmd run test
for ($run = 1; $run -le 3; $run++) {
    npm.cmd run test:e2e
    if ($LASTEXITCODE -ne 0) { throw "Playwright run $run failed" }
}
~~~

The Playwright suite covers authentication, employee creation, item CRUD and pagination, the three movement types, insufficient stock, role restrictions, worker completion, alert deduplication, Mailpit delivery, authenticated SSE and reconnect recovery, manual alert retry, movement filters, and CSV download. It drives Chromium through the same pages used by employees and checks results from the real backend, worker, and SMTP sink. Failed tests retain screenshots and traces under `frontend/test-results`. The HTML report is under `frontend/playwright-report`. [Playwright trace documentation](https://playwright.dev/docs/trace-viewer)

The opt-in React integration test is separate. Run it against a running isolated backend via the environment variables in the [frontend README](../frontend/README.md#verification).

## Recorded verification

| Check | Outcome |
| --- | --- |
| Maven `clean verify` | 145 tests passed, none skipped |
| JaCoCo | 92.50% line coverage (986/1,066), 80.44% branch coverage (292/363). The 80% line gate passed. |
| PIT | 82.97% mutation score (453/546), reported by PIT as 83%. The 60% gate passed. |
| Vitest | 24 regular tests passed. The one opt-in integration test passed in a separate run. |
| TypeScript, ESLint, production build | Passed. Vite reported one 627.81 kB minified chunk. |
| Playwright runs 1, 2, and 3 | 4 passed, 0 failed, 0 skipped in each run against the same final build. |

The browser suite used disposable PostgreSQL databases and a real Mailpit server. Recipient rejection was enabled only to create the failed delivery and was restored before the retry. The browser downloaded actual CSV content and refetched Inventory after a deliberately interrupted SSE connection. The 503-row export assertion in the backend suite also exercised the boundary between server-side batches.

An initial backend test failed at a timestamp boundary because PostgreSQL stores microseconds and the test compared JVM nanoseconds. The assertions now account for sub-microsecond precision. Earlier browser selectors left a searchable item dropdown closed or detached. The corrected suite opens the picker and verifies the selected value before continuing.

### Mutation findings and remaining coverage

The final PIT XML records 439 killed mutations, 14 timed out, 54 survived, and 39 had no coverage. PIT counts timeouts as detected mutations. The direct kill count alone is 80.40%. The preliminary scan reported worker run errors. The final scan, run on an isolated database and a source snapshot verified against the working tree, finished with zero run errors.

Two changes to the assertions killed three mutations that survived the preliminary scan. The SSE integration test now requires notices for the pending, processing, and completed movement states. The SMTP backoff test now checks the alert's recorded error after a failed delivery. The remaining survivors include SSE heartbeat and cleanup callbacks and some event publication paths for worker retries. The full report records their locations.

Final JaCoCo, PIT, and Playwright run logs are saved under `target/milestone-9`. The large CSV path was verified across database batches. Its limits still depend on the HTTP connection, the open read transaction, and browser memory, as described above.

## Changes by file

- **Alert retry** — `AlertController.java`, `LowStockAlertService.java`, `LowStockAlert.java`, `BackgroundJob.java`, and `BackgroundJobRepository.java`. The schema adds nullable `background_jobs.requested_by` and an index on job type, reference ID, and status.
- **Movement reports** — `MovementController.java`, `MovementService.java`, `StockMovement.java`, and `StockMovementRepository.java`, plus new `MovementFilter.java` and `MovementCsv.java`. The schema adds an index on the recorded employee ID, creation time, and movement ID.
- **Backend checks** — `pom.xml`, `LowStockAlertIntegrationTests.java`, `MovementApiTests.java`, `MovementWorkerIntegrationTests.java`, `StockEventStreamTests.java`, and new `MovementCsvTests.java`.
- **React UI** — `client.ts`, `queries.ts`, `Alerts.tsx`, and `MovementHistory.tsx`.
- **React and browser checks** — `workflows.test.tsx`, `events.test.tsx`, `live.test.tsx`, and new `reporting.test.tsx`, `playwright.config.ts`, `e2e/fixtures.ts`, and `e2e/workflows.spec.ts`. Supporting changes are in the npm manifests and the Vite, TypeScript, ESLint, and ignore files.
