# StockPilot API contract

All paths below are relative to `VITE_API_BASE_URL`. Protected calls use the `Authorization: Bearer <token>` header. Spring Security accepts the two local Vite origins on port 5173, exposes `Location`, and permits `Authorization`, `Content-Type`, and `Idempotency-Key`.

| Method and path | Input / filters | Result |
| --- | --- | --- |
| POST `/api/auth/login` | `email`, `password` | 200 with `accessToken`, `tokenType`, `expiresIn` in seconds, and `role`. Invalid credentials return 401. |
| GET `/api/items` | `search` matches SKU or name, `lowOnly`, `page`, `size` | 200, item page |
| GET `/api/items/{id}` | Item ID | 200, item |
| POST `/api/items` | `sku`, `name`, `unit`, `reorderLevel`, `reorderQty` | 201, item |
| PUT `/api/items/{id}` | Same fields as create | 200, item |
| DELETE `/api/items/{id}` | Item ID | 204, no body. History constraints may return 409. |
| POST `/api/movements` | `itemId`, `type`, `quantity`, optional `direction`, `reason`, `reference`. Requires `Idempotency-Key`. ADJUSTMENT requires direction and reason. | 201 for new job, 200 for an identical replay, 409 for conflicting reuse. Both successes return the movement and `Location`. |
| GET `/api/movements/{id}` | Movement ID | 200, current result |
| GET `/api/movements` | `itemId`, `type`, `status`, `createdBy`, `dateFrom`, `dateTo`, `page`, `size` | 200, movement page |
| GET `/api/movements/export` | The same filters, without paging | 200, UTF-8 CSV attachment |
| GET `/api/alerts` | `itemId`, `status`, `channel`, `page`, `size` | 200, alert page |
| POST `/api/alerts/{id}/retry` | Existing failed email alert ID | 202 queued for delivery, 404 unknown alert, or 409 ineligible. ADMIN and MANAGER. |
| GET `/api/events/stream` | Bearer header | 200, `text/event-stream`. ADMIN, STAFF, and MANAGER can receive stock and movement events. Alert events are restricted to ADMIN and MANAGER. |
| GET `/api/users` | `page`, `size` | 200, employee page |
| GET `/api/users/{id}` | User ID | 200, employee |
| POST `/api/users` | `name`, `email`, `role`, `password` | 201, employee |
| PUT `/api/users/{id}` | `name`, `email`, `role`, `enabled` | 200, employee |

A page is `{ content: [...], page: { number, size, totalElements, totalPages } }`. Requests are zero-based; the backend defaults to page 0 and size 20, with a maximum of 100. Inventory, movements, alerts, and employees are sorted by creation time and ID descending. Error JSON is `{ status, code, message, fieldErrors }`. The API also returns 400 for invalid input, 401 for rejected sessions, 403 for insufficient permissions, and 404 for missing resources.

- Item responses add `id`, `onHand`, `lowStock`, `createdAt`, and `updatedAt`. Only movement processing changes stock.
- Movement types are `IN`, `OUT`, and `ADJUSTMENT`. Directions are `INCREASE` and `DECREASE`; statuses are `PENDING`, `PROCESSING`, `COMPLETED`, and `FAILED`. Responses add `id`, `sku`, `status`, `balanceAfter`, `createdBy`, `createdAt`, `processedAt`, and `failureReason`.
- Alert rows contain `id`, `itemId`, `sku`, `itemName`, `onHand`, `reorderLevel`, `reorderQty`, `channel`, `status`, `lastError`, `createdAt`, and `sentAt`. Statuses are `QUEUED`, `SENT`, and `FAILED`; channels are `EMAIL` and `SLACK`.
- Employee rows contain `id`, `name`, `email`, `role`, `enabled`, `createdAt`, and `updatedAt`. Roles are `ADMIN`, `STAFF`, and `MANAGER`.
