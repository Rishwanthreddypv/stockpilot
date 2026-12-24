# StockPilot

StockPilot is a warehouse inventory and low-stock alert system. Milestone 2 adds item CRUD, case-insensitive SKU and name search, low-stock filtering, and paginated listing.

New items start with zero stock. The item API can change an item's SKU, name, unit and reorder settings. An item is low on stock when `onHand < reorderLevel`.

## Run the backend

Use JDK 21 and a local PostgreSQL instance. The development configuration expects the database `stockpilot_db` at `localhost:5433` and the database user `postgres`. Create the database if needed, set the database password in your shell, and start Spring Boot.

```powershell
createdb -h localhost -p 5433 -U postgres stockpilot_db
$databasePassword = Read-Host "PostgreSQL password" -AsSecureString
$env:DB_PASSWORD = [pscredential]::new('postgres', $databasePassword).GetNetworkCredential().Password
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

On macOS or Linux, set `DB_PASSWORD` in your shell and run `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`. The application serves requests at `http://localhost:8082`. Set `SPRING_DATASOURCE_URL` and `SPRING_DATASOURCE_USERNAME` if your database uses different connection settings.

With the `dev` profile active, set Postman to **No Auth** for `/api/items` and its subpaths. POST, PUT, and DELETE requests to those URLs also work without a CSRF token. Other API routes still require authentication, and `GET /actuator/health` is public in every profile.

Omit the profile flag to start with authentication required for all API routes. The default username is `user` and Spring prints its generated password at startup. For authenticated writes, obtain a CSRF token from the hidden `_csrf` field on the generated `GET /logout` page and send it in `X-CSRF-TOKEN` with the same session cookie.

## Item API

| Method | Path | Result |
| --- | --- | --- |
| POST | `/api/items` | Creates an item and returns 201 with a `Location` header |
| GET | `/api/items` | Returns a page of items with 200 |
| GET | `/api/items/{id}` | Returns an item with 200 |
| PUT | `/api/items/{id}` | Updates item configuration and returns 200 |
| DELETE | `/api/items/{id}` | Deletes an item and returns 204 |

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

## Run the tests and build

The unit tests use JUnit and Mockito. The integration tests use MockMvc with the security filters enabled and a dedicated PostgreSQL database named `stockpilot_test`. The integration tests create and drop their tables. Use a disposable database.

For a local PostgreSQL server, create `stockpilot_test`, then set `STOCKPILOT_TEST_DB_PORT`, `STOCKPILOT_TEST_DB_USER`, and `STOCKPILOT_TEST_DB_PASSWORD` to its port and test-role credentials. The defaults are port `55432`, user `stockpilot_test`, and an empty password.

```powershell
.\mvnw.cmd test
.\mvnw.cmd package
```

## Deferred work

The movement-history check that will block deletion with HTTP 409 is deferred until StockMovement exists. Any existing item can be deleted in this milestone. Stock movements and alerts, including background workers, queues and SSE, are future work. JWT issuance is also outside this milestone.
