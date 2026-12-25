# StockPilot

StockPilot is a warehouse inventory and low-stock alert system. Milestone 2 adds item CRUD, case-insensitive SKU and name search, low-stock filtering, and paginated listing.

New items start with zero stock. The item API can change an item's SKU, name, unit and reorder settings. An item is low on stock when `onHand < reorderLevel`.

Milestone 3 records stock movements and queues a durable PostgreSQL job for each new movement. The API leaves the stock quantity as it was until a worker processes the movement.

Milestone 4 runs the stock worker and applies accepted movements asynchronously.

Milestone 5 records low-stock alert history and queues email notifications in PostgreSQL.

## Run the backend

Use JDK 21 and a local PostgreSQL instance. The development configuration expects the database `stockpilot_db` at `localhost:5433` and the database user `postgres`. Create the database if needed, set the database password in your shell, and start Spring Boot.

```powershell
createdb -h localhost -p 5433 -U postgres stockpilot_db
$databasePassword = Read-Host "PostgreSQL password" -AsSecureString
$env:DB_PASSWORD = [pscredential]::new('postgres', $databasePassword).GetNetworkCredential().Password
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

On macOS or Linux, set `DB_PASSWORD` in your shell and run `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`. The application serves requests at `http://localhost:8082`. Set `SPRING_DATASOURCE_URL` and `SPRING_DATASOURCE_USERNAME` if your database uses different connection settings.

With the `dev` profile active, set Postman to **No Auth** for `/api/items`, `/api/movements`, their subpaths, and `GET /api/alerts`. Item and movement writes work without a CSRF token. Other API routes still require authentication, and `GET /actuator/health` is public in every profile.

Omit the profile flag to start with authentication required for all API routes. The default username is `user` and Spring prints its generated password at startup. For authenticated writes, obtain a CSRF token from the hidden `_csrf` field on the generated `GET /logout` page and send it in `X-CSRF-TOKEN` with the same session cookie.

## Item API

| Method | Path | Result |
| --- | --- | --- |
| POST | `/api/items` | Creates an item and returns 201 with a `Location` header |
| GET | `/api/items` | Returns a page of items with 200 |
| GET | `/api/items/{id}` | Returns an item with 200 |
| PUT | `/api/items/{id}` | Updates item configuration and returns 200 |
| DELETE | `/api/items/{id}` | Returns 204 if deleted or 409 if the item has movement or alert history |

List requests accept `search`, `lowOnly`, `page`, and `size`. Search matches a substring in the SKU or name. The default page is 0 and the default size is 20. Allowed sizes are 1 to 100. Results are sorted by creation time descending, with ID descending as a tie-breaker. A list response has a `content` array and `page` metadata with `size`, `number`, `totalElements`, and `totalPages`.

```powershell
curl.exe "http://localhost:8082/api/items?search=laptop&lowOnly=true&page=0&size=20"
```

Save this example request body as `item.json` for POST or PUT.

```json
{
  "sku": "LAP-01",
  "name": "Laptop Stand",
  "unit": "each",
  "reorderLevel": 5,
  "reorderQty": 10
}
```

```powershell
curl.exe -i -H "Content-Type: application/json" --data-binary '@item.json' http://localhost:8082/api/items
```

A successful create returns an item like this.

```json
{
  "id": 1,
  "sku": "LAP-01",
  "name": "Laptop Stand",
  "unit": "each",
  "onHand": 0,
  "reorderLevel": 5,
  "reorderQty": 10,
  "lowStock": true,
  "createdAt": "2026-12-24T10:30:00",
  "updatedAt": "2026-12-24T10:30:00"
}
```

Use the ID returned by POST in subsequent requests.

```powershell
$id = Read-Host "Item ID"
curl.exe "http://localhost:8082/api/items/$id"
curl.exe -H "Content-Type: application/json" -X PUT --data-binary '@item.json' "http://localhost:8082/api/items/$id"
curl.exe -i -X DELETE "http://localhost:8082/api/items/$id"
```

Invalid requests return 400, missing items return 404, and duplicate SKUs return 409. Here is an example response for an invalid SKU.

```json
{
  "status": 400,
  "code": "VALIDATION_ERROR",
  "message": "Invalid item request",
  "fieldErrors": {
    "sku": "SKU must contain only uppercase letters, numbers, and hyphens"
  }
}
```

## Movement API

| Method | Path | Result |
| --- | --- | --- |
| POST | `/api/movements` | Records a movement and queues a job. Returns 201 for a new request or 200 for a matching replay. Both include a `Location` header. |
| GET | `/api/movements/{id}` | Returns the current movement with 200 or returns 404 |
| GET | `/api/movements` | Returns history with 200 and the same `content` and `page` format as the item list |

Send an `Idempotency-Key` header with every POST. Choose a new key for each distinct business request and reuse the same key when retrying. A matching replay returns the existing movement with its current status and creates no extra job. A different request with the same key returns 409. Keys must contain 1–255 visible ASCII characters without spaces or commas. Missing or invalid keys return 400.

Create an item first and use its returned ID. This example uses item ID 1.

```json
{
  "itemId": 1,
  "type": "IN",
  "quantity": 10,
  "reference": "PO-1001"
}
```

For `OUT`, send the same shape with `"type": "OUT"` and a positive quantity. Use a JSON integer for quantity and strings for reason and reference. An `ADJUSTMENT` also requires a direction and a reason.

```json
{
  "itemId": 1,
  "type": "ADJUSTMENT",
  "quantity": 2,
  "direction": "DECREASE",
  "reason": "Physical inventory count"
}
```

With the `dev` profile active, paste either example into Postman as JSON and send the header `Idempotency-Key: stockpilot-test-001`. For curl, save the example as `movement.json`.

```powershell
curl.exe -i -H "Idempotency-Key: stockpilot-test-001" -H "Content-Type: application/json" --data-binary '@movement.json' http://localhost:8082/api/movements
```

Repeat the request with the same header to see 200. Change the quantity and send it again to see 409. Fetch the URL from `Location` to see the saved movement, or list matching movements by item, type, and status.

```powershell
curl.exe "http://localhost:8082/api/movements?itemId=1&type=IN&status=PENDING&page=0&size=20"
```

All list filters are optional. Results use zero-based pages, default to 20 records, allow at most 100 per page, and sort by creation time and ID from newest to oldest.

- `PENDING` means the movement is queued or waiting for another attempt. The response has no processed timestamp or resulting balance yet.
- `PROCESSING` means a worker claimed the job.
- `COMPLETED` includes the processed time and resulting balance.
- `FAILED` includes the time and reason for terminal failure. Its resulting balance is null.

Anonymous development requests are recorded as `dev-user`. Otherwise `createdBy` comes from Spring Security's authenticated principal. An item with any movement history, including pending movements, cannot be deleted.

## Background worker

The application starts the worker by default. The worker polls PostgreSQL for due `PROCESS_MOVEMENT` and `SEND_ALERT` jobs. A short transaction uses `SELECT ... FOR UPDATE SKIP LOCKED` to claim the earliest available job of each type and skip locked rows. Claiming increments `attempts` and sets `lease_until`. The attempt number identifies that lease.

The processing transaction locks the job and checks its attempt and lease, then locks the movement and item. It applies the movement to the current confirmed balance and commits the item, movement, and job updates together. A completed movement keeps its original balance and timestamp even if another job references it.

Insufficient stock and stock overflow fail immediately. Unexpected processing failures roll back the stock transaction. A separate transaction records a safe error and schedules the job after an exponential delay. With the default settings, retries become due after one second and then two seconds. The third failed attempt is terminal. If a worker exits before recording a result, a later poll recovers the expired lease using the same retry limit. Recovery updates the job and movement status without changing stock.

Choose a lease long enough for ordinary claim-to-processing delays. Longer leases increase recovery time after a crash. If a processing transaction already holds the job lock when its lease expires, recovery skips that row until the lock is released. An old attempt cannot write after a newer claim has been issued. Run worker instances with synchronized clocks and the same time zone because the existing database timestamps use local time.

| Property | Default | What it controls |
| --- | --- | --- |
| `stockpilot.worker.enabled` | `true` | Starts automatic polling |
| `stockpilot.worker.poll-interval-ms` | `1000` | Delay after each poll |
| `stockpilot.worker.batch-size` | `10` | Maximum recoveries and maximum attempts per job type in each poll |
| `stockpilot.worker.max-attempts` | `3` | Total attempts per job, including the first (valid range 1–31) |
| `stockpilot.worker.initial-retry-delay-ms` | `1000` | Starting delay, doubled on later retries and capped at one hour |
| `stockpilot.worker.lease-duration-ms` | `30000` | Claim lifetime. Email delivery and its outcome recording should fit in this window. |

Set `STOCKPILOT_WORKER_ENABLED=false` before startup to pause processing on that instance. The API can still queue jobs. Integration tests disable the scheduler and invoke the worker or its transaction services directly.

### Verify in Postman and PostgreSQL

1. Start the backend with `dev` and the worker enabled. Set Postman to **No Auth** and create an item with a new SKU.
2. Send an `IN` movement for that item with quantity 10 and a fresh `Idempotency-Key`. The POST returns `201` and `PENDING`.
3. Poll the URL in `Location` until it shows `COMPLETED`, `balanceAfter: 10`, and a processed timestamp. Fetch the item and check `onHand: 10`.
4. Submit an `OUT` movement for quantity 11 with a different key. It should become `FAILED` with an insufficient-stock reason. The item balance should remain 10.

In `psql`, replace 123 with the movement ID from Postman and run the query for either movement.

```sql
\set movement_id 123
SELECT m.id, m.status AS movement_status, m.balance_after, m.failure_reason,
       i.on_hand, j.status AS job_status, j.attempts, j.lease_until, j.last_error
FROM stock_movements m
JOIN items i ON i.id = m.item_id
JOIN background_jobs j ON j.reference_id = m.id AND j.type = 'PROCESS_MOVEMENT'
WHERE m.id = :movement_id;
```

## Low-stock alerts

Stock is low when `onHand < reorderLevel`. A successful movement that leaves stock low starts an episode if the item has no active episode. Further movements in the same episode leave the existing alert alone. At reorder level 10, balances of 20 → 5 → 3 → 10 → 8 produce two alerts, one at 5 and another at 8. Equality ends the episode.

Item creation and failed movements produce no alerts. A configuration edit starts an episode if its new threshold changes the item from normal to low. Lowering the threshold to or below confirmed stock resets the episode. Configuration edits and stock movements take the same item row lock. A new alert and its `SEND_ALERT` job commit together with the item update. History keeps the SKU, product name, stock, threshold, and suggested reorder quantity as they were when the alert was created.

The email worker prepares the message in a short transaction, sends it without holding database locks, and records `SENT` only after SMTP accepts it. A transient failure leaves the alert `QUEUED` during exponential backoff. Exhausted retries or definite address, authentication, or message preparation errors mark the alert and job `FAILED` with a safe error summary. SMTP availability affects delivery status. The inventory health check remains independent.

Email delivery is at-least-once across the crash window after SMTP acceptance and before the database records `SENT`. A retry can send another copy in that window. Attempts are bounded, so a persistently unavailable provider can still leave the alert failed. A job for an alert already marked `SENT` completes without sending again.

### Start Mailpit and verify in Postman

1. Run `docker compose up -d mailpit`. The Compose service binds SMTP port 1025 and the web inbox on port 8025 to loopback. [Mailpit Docker documentation](https://mailpit.axllent.org/docs/install/docker/)
2. Start the backend with the `dev` profile and automatic polling enabled. In Postman, use **No Auth**.
3. Create an item with reorder level 10 and reorder quantity 30. Submit an `IN` movement of 20 and wait for completion. Submit an `OUT` movement of 15 with a different idempotency key.
4. Poll `GET /api/alerts?itemId=<id>` for `SENT`. Open the [local Mailpit inbox](http://localhost:8025) and verify the message includes the SKU, stock 5, reorder level 10, and suggested reorder quantity 30.

| Setting | Local default |
| --- | --- |
| `SPRING_MAIL_HOST` | `localhost` |
| `SPRING_MAIL_PORT` | `1025` |
| `STOCKPILOT_ALERT_FROM` | `stockpilot@example.test` |
| `STOCKPILOT_ALERT_RECIPIENT` | `inventory@example.test` |

Mailpit captures mail locally. Its SMTP connection uses no login. When configuring another SMTP host, provide `SPRING_MAIL_USERNAME` and `SPRING_MAIL_PASSWORD` through the environment and supply the appropriate `spring.mail.properties[mail.smtp.auth]` and `spring.mail.properties[mail.smtp.starttls.enable]` settings. The local connection, read, and write timeouts default to 3 seconds each. [Spring Boot email configuration](https://docs.spring.io/spring-boot/reference/io/email.html)

### Alert history

`GET /api/alerts` returns the same paginated shape as item and movement history. It supports optional `itemId`, `status`, `channel`, `page`, and `size` filters, defaults to page 0 and size 20, and allows up to 100 rows per page. Newest creation time and ID come first. For example, use `/api/alerts?itemId=1&status=SENT&channel=EMAIL&page=0&size=20`.

The response includes snapshots, delivery status, and a safe error summary. Recipient addresses stay out of the API. Outside the `dev` profile, authentication is required.

## Run the tests and build

The unit tests use JUnit and Mockito. The integration tests use a dedicated PostgreSQL database named `stockpilot_test` and keep the security filters enabled for MockMvc. They exercise concurrent job claims, stock locking, retries, expired leases, and rollback at commit. The integration tests create and drop their tables. Use a disposable database.

For a local PostgreSQL server, create `stockpilot_test`, then set `STOCKPILOT_TEST_DB_PORT`, `STOCKPILOT_TEST_DB_USER`, and `STOCKPILOT_TEST_DB_PASSWORD` to its port and test-role credentials. The defaults are port `55432`, user `stockpilot_test`, and an empty password.

```powershell
.\mvnw.cmd test
.\mvnw.cmd package
```

## Deferred work

EMAIL is the supported delivery channel. SLACK is reserved for future delivery. JWT authentication, role-based authorization, and live UI updates are deferred.
