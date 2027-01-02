# StockPilot local inventory seed

These scripts are scoped to PostgreSQL 19 at `127.0.0.1:5433`, database `stockpilot_db`, role `postgres`. The connection guard also accepts IPv6 loopback. The PowerShell commands pin both the host name and its numeric address. Store the local-only database password in PostgreSQL's password file outside the repository. Keep the file readable only by your account.

## Inspect, back up, and seed

Run these commands from the repository root in a fresh Windows PowerShell session. Keep the local application idle during the backup and the seed so the before-and-after counts can be compared. Inspect the schema and review the existing counts and any triggers before continuing.

~~~powershell
Get-ChildItem Env: | Where-Object { $_.Name -like 'PG*' } |
    ForEach-Object { Remove-Item -LiteralPath ('Env:' + $_.Name) }
$pg19 = 'C:/Program Files/PostgreSQL/19/bin'
$localDb = 'host=127.0.0.1 hostaddr=127.0.0.1 port=5433 dbname=stockpilot_db user=postgres connect_timeout=5'
& "$pg19/psql.exe" -X -w -d $localDb -f database/local-seed/inspect.sql
if ($LASTEXITCODE) { throw 'Local identity or schema inspection failed' }
~~~

Compare the actual `public.items` table to the application entity. The seed needs a generated ID, a unique SKU, required text and timestamps, nonnegative stock and reorder level, a positive reorder quantity, and a boolean `low_stock_active`. Review movements, alerts, jobs, and item triggers. Stop if the schema differs or a trigger would enqueue work.

~~~powershell
$backupDir = Join-Path $env:LOCALAPPDATA 'StockPilot/local-seed-backups'
New-Item -ItemType Directory -Force -Path $backupDir | Out-Null
$backupPath = Join-Path $backupDir ("stockpilot_db-{0}-{1}.dump" -f (Get-Date -Format yyyyMMdd-HHmmss), [guid]::NewGuid().ToString('N').Substring(0,8))
& "$pg19/pg_dump.exe" -w -d $localDb --format=custom --file $backupPath
if ($LASTEXITCODE -or !(Test-Path -LiteralPath $backupPath) -or (Get-Item -LiteralPath $backupPath).Length -eq 0) {
    throw 'Backup failed'
}
& "$pg19/pg_restore.exe" --list $backupPath | Out-Null
if ($LASTEXITCODE) { throw 'Backup archive could not be read' }

& "$pg19/psql.exe" -X -w -d $localDb -v backup_verified=true -f database/local-seed/seed.sql
if ($LASTEXITCODE) { throw 'Seed failed' }
& "$pg19/psql.exe" -X -w -d $localDb -f database/local-seed/verify.sql
if ($LASTEXITCODE) { throw 'Persisted seed failed verification' }
~~~

The seed uses one bulk transaction. A complete matching prefix is a no-op and a partial or conflicting prefix raises an error. [catalog.sql](catalog.sql) assigns deterministic product names from five product families. Descriptions and package sizes are illustrative inventory data. The generated SKU is a StockPilot identifier and appears at the end of each name. The application treats stock as low strictly below the reorder threshold. The seed writes directly to `items`, leaves the alert-episode flag false, and compares movement, account, alert, and job counts before commit. Compare the read-only verification output with the inspection output and record the results in [SEED_REPORT.md](SEED_REPORT.md).

## Refresh the catalog on an existing seed

After inspecting the database and verifying a fresh backup as above, use the explicit rename command for a database with 120,000 seed items and nine original items. It changes only mismatched seed names and compares every original row and every non-name field inside the transaction. A repeat run with the current catalog updates zero rows.

~~~powershell
& "$pg19/psql.exe" -X -w -d $localDb -v backup_verified=true -f database/local-seed/rename.sql
if ($LASTEXITCODE) { throw 'Catalog update failed' }
& "$pg19/psql.exe" -X -w -d $localDb -f database/local-seed/verify.sql
if ($LASTEXITCODE) { throw 'Persisted catalog failed verification' }
~~~

## Local authentication

Use the local Spring Boot backend only. Pin its JDBC URL to `jdbc:postgresql://127.0.0.1:5433/stockpilot_db`, bind it to `127.0.0.1`, keep the worker disabled, and use Hibernate `validate` when starting a dedicated verification instance. Verify successful `POST /api/auth/login` responses have the expected role and a nonempty Bearer token. Discard tokens after the checks. A valid email and incorrect password should return HTTP 401.

`POST /api/users` requires an authenticated ADMIN and uses the application's BCrypt encoder. The application's bootstrap can initialize the first enabled ADMIN only when none exists. Reuse verified local test accounts when available. The local `database/local-seed/.env.seed-auth/known.json` file uses `adminEmail`, `adminPassword`, `staffEmail`, `staffPassword`, `managerEmail`, and `managerPassword`. The directory is Git-ignored and restricted to the current Windows user.

## Optional cleanup

Cleanup is a separate, destructive step. Create and verify a fresh local backup before invoking it. The script requires explicit confirmation and refuses a partial, edited, or referenced seed dataset. It checks item foreign keys and both known history tables. The seed or verification process never calls it.

~~~powershell
& "$pg19/psql.exe" -X -w -d $localDb -v cleanup_confirmed=true -f database/local-seed/cleanup.sql
if ($LASTEXITCODE) { throw 'Cleanup stopped' }
~~~
