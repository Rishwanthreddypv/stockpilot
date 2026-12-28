# StockPilot performance verification

The isolated PostgreSQL 18 database contained 120,000 movements, 500 items, and 48 synthetic employees, in addition to the bootstrap administrator. Movement timestamps covered January 1 through March 25, 2025. The seed includes IN, OUT, and ADJUSTMENT for each of four states: PENDING, PROCESSING, COMPLETED, and FAILED. The movement insert took 7.49 seconds. The worker was disabled and the database contained no jobs.

The test ran on Windows (NT 10.0.26300) with an Intel Core i5-12500H, 16 logical CPUs, 8 GiB RAM, Java 27.0.1.1, and Node 24.14.0. The Spring Boot process used a 128–512 MiB heap and four active processors. The client used authenticated loopback HTTP, page size 20, two warm-ups, and 15 sequential samples per JSON route. CSV was streamed and measured once per variant. These measurements describe a local dataset and workload.

## HTTP timing

| Query | Matches | Baseline p50 / p95 (ms) | Final p50 / p95 (ms) |
| --- | ---: | ---: | ---: |
| First movement page | 120,000 | 19.27 / 29.01 | 31.59 / 47.63 |
| Page at offset 100,000 | 120,000 | 58.07 / 74.28 | 60.51 / 103.51 |
| Date range | 8,640 | 10.58 / 12.71 | 18.04 / 22.97 |
| Employee | 2,496 | 13.41 / 21.69 | 19.71 / 28.21 |
| Date, employee, type, and status | 49 | 12.55 / 14.59 | 22.13 / 29.59 |
| Inventory substring and low stock | 40 | 11.58 / 13.36 | 11.43 / 15.81 |

The JSON query code is identical in both runs. The change affects later CSV batches only. Differences between the short loopback samples show variability across JVM launches and local workloads.

| Export | Rows | Bytes, both runs | Baseline first chunk / total (ms) | Final first chunk / total (ms) |
| --- | ---: | ---: | ---: | ---: |
| Combined filter | 49 | 5,517 | 20.75 / 21.40 | 32.78 / 33.18 |
| Entire history | 120,000 | 14,854,502 | 17.45 / 3,442.30 | 30.51 / 2,730.43 |

Full export time fell by 20.7% in this pair of runs. Both runs returned the expected row and byte counts. Windows process private bytes sampled every 250 ms across the full benchmark rose from 380.7 MiB to a 403.8 MiB peak before the change and from 369.4 MiB to a 389.5 MiB peak after it. This process-wide sample includes JVM overhead and transient allocations.

## PostgreSQL plans

| Query | Execution time (ms) |
| --- | ---: |
| First movement page | 0.200 |
| Deep offset 100,000 | 97.586 |
| Exact total count | 24.360 |
| Date range | 0.166 |
| Employee | 0.174 |
| Combined filters | 0.186 |
| CSV midpoint, compound cursor | 14.994 |
| CSV midpoint, compound cursor plus timestamp bound | 1.512 |
| Inventory substring and low stock | 1.122 |

The existing `idx_movement_created (created_at, id)` serves newest-first and date queries via backward scans. `idx_movement_employee_created (created_by, created_at, id)` serves the employee and combined queries. Movement history and CSV fetch the SKU with the movement through the existing item join, so they avoid per-row SKU lookups. The paginated response still uses an exact count. At offset 100,000 PostgreSQL visits and discards the earlier entries even with the index. The inventory lookup used a sequential scan of 500 items and sorted 40 matches, so these measurements did not justify another index.

Previously, the compound CSV cursor caused PostgreSQL to filter out 60,001 preceding records at the midpoint. The logically equivalent upper bound on the timestamp gives PostgreSQL an index condition. The ID comparison still disambiguates movements with equal timestamps. CSV uses a repeatable-read snapshot and streams batches of 500. Each batch query can read one extra row to detect a following batch. The persistence context is cleared between batches. Large exports hold a connection and snapshot until all matches are streamed. Use the existing filters to narrow an export when appropriate.

## Reproduce in Windows PowerShell

Use a PostgreSQL 18 server with a disposable role on loopback. Create a fresh database named `stockpilot_performance` in that isolated server. The seed refuses another database name or an already seeded database. Use the actual port and credentials for this disposable PostgreSQL instance. From the repository root:

~~~powershell
$pg = 'C:/Program Files/PostgreSQL/18/bin'
$pgPort = '55440'
$pgUser = '<isolated PostgreSQL role>'
$env:PGPASSWORD = '<isolated PostgreSQL password>'
& "$pg/createdb.exe" -h 127.0.0.1 -p $pgPort -U $pgUser stockpilot_performance

$env:SPRING_DATASOURCE_URL = "jdbc:postgresql://127.0.0.1:${pgPort}/stockpilot_performance"
$env:SPRING_DATASOURCE_USERNAME = $pgUser
$env:DB_PASSWORD = $env:PGPASSWORD
$env:SPRING_JPA_SHOW_SQL = 'false'
$env:SPRING_JPA_OPEN_IN_VIEW = 'false'
$env:SERVER_ADDRESS = '127.0.0.1'
$env:PORT = '18084'
$env:STOCKPILOT_WORKER_ENABLED = 'false'
$env:STOCKPILOT_ADMIN_ENABLED = 'true'
$env:STOCKPILOT_ADMIN_EMAIL = 'performance-admin@example.test'
$env:STOCKPILOT_ADMIN_NAME = 'Performance Administrator'
$env:STOCKPILOT_ADMIN_PASSWORD = [guid]::NewGuid().ToString('N')
$env:STOCKPILOT_PERF_PASSWORD = $env:STOCKPILOT_ADMIN_PASSWORD
$key = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($key)
$env:STOCKPILOT_JWT_SECRET = [Convert]::ToBase64String($key)

.\mvnw.cmd --batch-mode --no-transfer-progress '-Dmaven.test.skip=true' package
$benchmarkApp = Start-Process -PassThru -WindowStyle Hidden -FilePath java.exe -ArgumentList @(
  '-Xms128m', '-Xmx512m', '-XX:ActiveProcessorCount=4', '-jar', 'target/stockpilot-0.0.1-SNAPSHOT.jar'
)
~~~

Once `Invoke-RestMethod http://127.0.0.1:18084/actuator/health` returns UP, continue in the same shell:

~~~powershell
& "$pg/psql.exe" -X -h 127.0.0.1 -p $pgPort -U $pgUser -d stockpilot_performance -f scripts/performance/seed.sql
& "$pg/psql.exe" -X -h 127.0.0.1 -p $pgPort -U $pgUser -d stockpilot_performance -f scripts/performance/plans.sql
$env:STOCKPILOT_PERF_EMPLOYEE_ID = (& "$pg/psql.exe" -X -h 127.0.0.1 -p $pgPort -U $pgUser -d stockpilot_performance -Atc "select id from app_users where email='performance-actor-1@example.test'").Trim()
node.exe scripts/performance/measure.mjs
Stop-Process -Id $benchmarkApp.Id
~~~
