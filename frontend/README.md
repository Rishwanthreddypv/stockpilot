# StockPilot frontend

React 19, TypeScript, Vite, Mantine, Mantine Form and Notifications, React Router, TanStack Query, Zustand, and native Fetch. The UI uses the existing Spring Boot API.

## Run locally

1. Start PostgreSQL and the Spring Boot backend using the [repository README](../README.md). Keep the job worker enabled. Start Mailpit separately if you want to inspect captured email.
2. Use Node 20.19+ or Node 22.12+. From `frontend/`, run:

```sh
npm install
npm run dev
```

3. Open `http://127.0.0.1:5173` and sign in with a backend account. The backend defaults to `http://localhost:8082`. Set `VITE_API_BASE_URL` in `.env.local` if it uses another origin. The variable is a public URL, so keep credentials out of all frontend environment files. Restart Vite after changing it.
4. If the frontend runs on a different origin, include that exact origin in the backend's `STOCKPILOT_CORS_ORIGINS`. The default already includes both Vite loopback addresses.

Production builds use the site's own origin by default. For separately hosted static assets, set `VITE_API_BASE_URL` to the public HTTPS API origin before running the build. See the [deployment guide](../docs/deployment.md#render-setup) for the SPA rewrite and CORS setup.

## Roles and sessions

| Feature | ADMIN | STAFF | MANAGER |
| --- | --- | --- | --- |
| Dashboard, inventory, movement history | Yes | Yes | Yes |
| Item create, edit, delete | Yes | | |
| Record IN and OUT | Yes | Yes | Yes |
| Record ADJUSTMENT | | | Yes |
| Read alert history | Yes | | Yes |
| Manage employees | Yes | | |

The login page sends the credentials directly to Spring Boot and stores its JWT, role, expiry, and the entered account email in Zustand. Session storage survives reloads in the same tab. It is accessible to JavaScript, so strong XSS prevention is essential. Frontend guards improve usability. Spring Security decides which requests are authorized. A rejected Bearer token or local expiry clears the session and query cache. A 403 leaves the user signed in and displays a permission error.

## Movements and retries

Each new intended movement gets a UUID idempotency key. An unchanged retry after a network error or uncertain server response uses the same key while the form stays open. A changed payload or a new submission after success gets a new key. Requests stay disabled while a submission is in flight. If the tab closes during an uncertain request, check history before submitting it again.

The POST response is acceptance for asynchronous processing. The result panel polls GET every two seconds for up to one minute and stops on completion, failure, or a fetch error. The user can also check manually or open history. A terminal result refreshes the relevant query groups. Confirmed stock comes from Spring Boot.

## Live updates

The authenticated layout starts one fetch-based SSE connection with the current Bearer JWT. It closes when the user signs out or the token changes. The sidebar shows the connection status. Restoring a connection refreshes the currently displayed REST data. The movement result panel retains bounded polling so a pending write can still be confirmed if the stream is interrupted. See the [server-side event contract and two-tab verification steps](../README.md#live-updates-in-the-react-frontend).

## Read the code in this order

The app lives in `src/`. API access, session state, and shared layout have their own folders. Page code lives in `src/features/`, with one folder per feature. Tests live in `src/test/`.

| Start with | What to follow |
| --- | --- |
| `src/main.tsx`, then `src/App.tsx` | Providers and React Router. The route tree mounts protected pages inside the shared layout. |
| `src/auth/LoginPage.tsx`, `authStore.ts`, `RequireAuth.tsx` | Mantine validates the login form. Zustand persists the session and route guards check it. |
| `src/api/client.ts`, `types.ts`, `queries.ts` | Fetch adds the Bearer header and passes AbortSignal through. TanStack Query groups cache entries by resource and filters. |
| `src/components/AppLayout.tsx` and `auth/permissions.ts` | AppShell arranges the header and responsive menu. Allowed roles determine which links appear. |
| `src/features/items/Inventory.tsx` | A table, filters, modal forms, and mutations. Forms send typed JSON and display backend field errors. |
| `src/features/movements/MovementForm.tsx` and `submission.ts` | Idempotency and bounded polling. |
| `src/events/useStockEvents.ts`, then the backend `events/` package | The layout opens one stream. Named frames refresh query groups. Follow `StockEventStream` back to the write services to see after-commit delivery. |
| The history, alerts, employees, and dashboard features | The same list and detail patterns with their actual API contracts. |
| `src/styles.css` | The only local stylesheet. It handles a few shared backgrounds, active links, and the login layout. Mantine supplies the theme, spacing, responsive grids, tables, and forms. |

See [API contract](API.md) for the existing backend routes and fields.

## Verification

The [Milestone 9 guide](../docs/milestone-9.md) covers the live Playwright suite, local PostgreSQL and Mailpit setup, and the three-run verification procedure. In the app, use **Retry notification** on a failed email alert, or apply filters in Movement History before choosing **Export CSV**.

```sh
npm run build
npm run lint
npm run test
```

The Vitest suite covers login, route permissions, logout, 401 handling, validation, idempotency headers, movement status polling, and SSE authentication, cleanup, event invalidation, and reconnection. Its request doubles are confined to tests.

The opt-in integration test uses the real backend and writes test data. Use a disposable database with the worker enabled. Set `VITE_API_BASE_URL`, `STOCKPILOT_LIVE_ADMIN_EMAIL`, and `STOCKPILOT_LIVE_ADMIN_PASSWORD` in the shell, then run `npm run test -- src/test/live.test.tsx`. The test creates its own STAFF and MANAGER accounts.

For live verification, use ADMIN to add, view, edit, and delete an item without history and to create STAFF and MANAGER accounts. Sign in as STAFF to record IN/OUT and review history. Sign in as MANAGER to submit an ADJUSTMENT and read alert history. Lower stock below its reorder threshold to verify a new low-stock alert. All three roles should be able to refresh and return to their session in the same tab.

## Supported limits

- Spring Boot has no password-reset or current-profile endpoint. The header shows the email used at login. Employee list and detail responses omit password hashes.
- Dashboard metrics use pagination totals. Processing counts represent `PROCESSING`; pending jobs remain visible in movement history.
- Alert history displays captured inventory values and delivery status. Email delivery remains a backend operation. Slack appears as a history filter because it is a backend enum.
- Quantity inputs use JavaScript safe integers. Timestamps are displayed from the backend's local date-time values, which have no timezone.
