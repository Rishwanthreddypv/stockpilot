# StockPilot deployment guide

The React site calls a Spring Boot API over HTTPS. PostgreSQL stores inventory, movements, alerts, and the background job queue. The Spring worker claims jobs from PostgreSQL and calls the configured SMTP server. Each running backend publishes its own SSE events after commits. React refetches REST data after reconnecting and retains movement polling for pending results.

## Verify locally with PowerShell

The original dev startup and Mailpit-only Compose file remain available from the [project README](../README.md). The new demo is a separate Compose project. It uses its own named PostgreSQL volume and sends email to an internal Mailpit SMTP service. Only the frontend, backend, and Mailpit web UI publish loopback ports.

From the repository root, copy the template if you do not already have a demo environment file. Generate fresh local credentials. The generated values stay in the shell and are not printed. Keep the same database password while reusing the same named volume.

~~~powershell
if (!(Test-Path .env.demo)) { Copy-Item .env.example .env.demo }
$env:STOCKPILOT_DEMO_DB_PASSWORD = [guid]::NewGuid().ToString('N')
$env:STOCKPILOT_ADMIN_PASSWORD = [guid]::NewGuid().ToString('N')
$key = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($key)
$env:STOCKPILOT_JWT_SECRET = [Convert]::ToBase64String($key)

docker compose --env-file .env.demo -f compose.demo.yml config --quiet
docker compose --env-file .env.demo -f compose.demo.yml up --build --wait
docker compose --env-file .env.demo -f compose.demo.yml ps
Invoke-RestMethod http://127.0.0.1:18082/actuator/health
Start-Process 'http://127.0.0.1:15170'
Start-Process 'http://127.0.0.1:18025'
~~~

The first login uses the demo email in .env.demo and the bootstrap password you set. For future PowerShell sessions, supply the original local secrets securely. Use a file ignored by Git or a password manager. The first startup creates the demo schema. After verifying login, set STOCKPILOT_ADMIN_ENABLED=false and remove the bootstrap password from the service environment.

To verify the running demo, create a disposable item with reorder level 10. Submit IN 20, then open Inventory in a second signed-in tab and check that the live indicator is connected. Submit OUT 15 and confirm that the Inventory tab shows 5 without a reload. Reload the Inventory route to check the SPA rewrite. Open the Mailpit inbox for the item's low-stock email, then export Movement History and check for both movements.

Stop the demo with the following command to retain the named volume.

~~~powershell
docker compose --env-file .env.demo -f compose.demo.yml down
~~~

The backend Dockerfile compiles on Java 21 and runs the packaged JAR on a non-root Java 21 runtime. The frontend Dockerfile builds static files and uses unprivileged Nginx. Nginx serves React Router fallback, proxies /api to the backend, and disables response buffering so SSE and CSV can stream. In a demo build the browser uses the same origin for the API. In a hosted static build, pass the public HTTPS API URL at build time.

## CI and quality checks

StockPilot CI runs for pull requests into main and pushes to main. Its backend job uses the Maven wrapper, Java 21, and a disposable PostgreSQL service. Set the repository Actions secret `CI_DB_PASSWORD` to a password dedicated to that service. The extended quality workflow uses the same secret for its disposable databases. GitHub withholds Actions secrets from fork and Dependabot pull requests by default. The PostgreSQL jobs require the secret to start. [GitHub Actions secrets](https://docs.github.com/en/code-security/reference/secret-security/secret-types)

The frontend job uses Node 22 and `npm ci --ignore-scripts`, then runs the lockfile-installed TypeScript compiler, ESLint, Vitest, and the Vite build. The CI and Docker installs keep optional dependencies enabled so esbuild can load the platform binary from the lockfile. Download the Surefire and JaCoCo artifact from the GitHub Actions run. [esbuild installation](https://esbuild.github.io/getting-started/#download-a-build)

Start the extended workflow manually to run PIT. It keeps the Maven configuration and 60% mutation threshold. It is deliberately separate from the pull-request workflow because it runs the integration tests against mutations serially. The optional SonarQube job runs on main when SONAR_HOST_URL is configured. Provide the HTTPS-reachable server URL and project key as repository variables SONAR_HOST_URL and SONAR_PROJECT_KEY. Store a project-scoped SONAR_TOKEN as an Actions secret. GitHub-hosted runners need network access to that server. A workstation's loopback SonarQube is only suitable for a local scanner. [SonarScanner for Maven](https://docs.sonarsource.com/sonarqube-server/latest/analyzing-source-code/scanners/sonarscanner-for-maven/)

Local reproduction uses a disposable PostgreSQL database named stockpilot_test. The tests create and drop their tables. Use an isolated database account and port. Maven verify enforces the existing 80% JaCoCo line threshold. [Milestone 9 test database setup](milestone-9.md#run-the-checks-in-windows-powershell)

~~~powershell
$env:STOCKPILOT_TEST_DB_PORT = '5433'
$env:STOCKPILOT_TEST_DB_USER = '<disposable test database user>'
$env:STOCKPILOT_TEST_DB_PASSWORD = '<disposable test database password>'
.\mvnw.cmd --batch-mode --no-transfer-progress clean verify
.\mvnw.cmd --batch-mode --no-transfer-progress org.pitest:pitest-maven:mutationCoverage

Set-Location frontend
npm.cmd ci --ignore-scripts
.\node_modules\.bin\tsc.cmd --noEmit
npm.cmd run lint
npm.cmd run test
npm.cmd run build
Set-Location ..
~~~

Run this from the repository root to check the GitHub Actions syntax locally, with a read-only repository mount.

~~~powershell
$root = (Get-Location).Path
docker run --rm --mount "type=bind,source=$root,target=/repo,readonly" -w /repo rhysd/actionlint:1.7.12 -color
~~~

See the [performance report](performance.md#reproduce-in-windows-powershell) for the separate database seed and benchmark commands.

## Render setup

Use a new, approved environment for initial setup and testing. Create resources only after the owner approves the account, plan, and costs.

1. **Managed PostgreSQL.** Choose the same Render region as the backend. Use Render's provided connection details to construct a JDBC URL with the PostgreSQL host, port, and database name. Use TLS. Prefer sslmode=verify-full with the certificate chain trusted by the driver and with the hostname that the certificate covers. The PostgreSQL JDBC Java trust-store option can be set with sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory when the required issuer is already trusted. Confirm the selected internal or external connection's TLS settings with Render before enabling traffic. Restrict external database access. [Render PostgreSQL connections](https://render.com/docs/postgresql-creating-connecting)
2. **Spring Boot web service.** Choose Docker, repository root, and Dockerfile at ./Dockerfile. Deploy the reviewed commit with SPRING_PROFILES_ACTIVE=prod. Render supplies PORT, and the application binds to it. Set the HTTP health check to /actuator/health. The health endpoint includes database health. Validate a fresh staging database by authorizing a one-time schema initialization with SPRING_JPA_HIBERNATE_DDL_AUTO=update, then switch back to validate. On an existing production database, apply reviewed schema changes only through an approved separate operation. [Render web services](https://render.com/docs/web-services) · [Health checks](https://render.com/docs/health-checks)
3. **React static site.** Set the root directory to `frontend`, build command to `npm ci && npm run build`, and publish directory to `dist`. Set `NODE_VERSION` to `>=22.12.0 <23` and `VITE_API_BASE_URL` to the deployed backend's HTTPS origin before the build. Add a **Rewrite** from `/*` to `/index.html` for React Router. Set the backend CORS origin to the static site's exact HTTPS origin and redeploy the backend. [Render static sites](https://render.com/docs/static-sites) · [Node version](https://render.com/docs/node-version) · [Redirects and rewrites](https://render.com/docs/redirects-rewrites)
4. **External SMTP.** Configure an SMTP provider using a verified sender and authenticated TLS. The prod profile enables required STARTTLS. On Render Free, common SMTP ports 25, 465, and 587 are blocked. Use a provider-supported TLS port the hosting plan permits, or obtain approval for a suitable plan. Confirm delivery with a controlled test recipient. Free web services can spin down, free database instances can expire, and queued jobs need a running backend. [Render free service limits](https://render.com/docs/free)
5. **Release control.** Initially use manual deployments. If connecting Render to a Git branch for CD, use the reviewed main branch and Render's after-CI-checks-pass option where available. The GitHub workflows themselves have read-only repository permissions and contain no deployment credentials. [Render deploys](https://render.com/docs/deploys)

### Configuration reference

| Variable | Purpose |
| --- | --- |
| PORT | Render sets the backend HTTP port. Local default is 8082. |
| SPRING_PROFILES_ACTIVE | Set to prod for Render. |
| SPRING_DATASOURCE_URL | TLS PostgreSQL JDBC URL. Alternatively set STOCKPILOT_JDBC_URL in prod. |
| SPRING_DATASOURCE_USERNAME | Dedicated database role. Alternatively set STOCKPILOT_DB_USER in prod. |
| DB_PASSWORD | Database password secret. SPRING_DATASOURCE_PASSWORD is also supported. |
| STOCKPILOT_JWT_SECRET | Base64-encoded signing key of at least 32 random bytes. Reuse the key across ordinary redeploys. |
| STOCKPILOT_JWT_TTL | Session lifetime, for example 30m. |
| STOCKPILOT_ADMIN_ENABLED | Temporary first-account switch. Set false after successful bootstrap. |
| STOCKPILOT_ADMIN_NAME, STOCKPILOT_ADMIN_EMAIL, STOCKPILOT_ADMIN_PASSWORD | First account details, used only for bootstrap. Store the password as a secret. |
| STOCKPILOT_CORS_ORIGINS | Comma-separated exact allowed origins such as the deployed React site. Omit paths and trailing slashes. |
| STOCKPILOT_WORKER_ENABLED | Keep true for automatic movement and delivery processing. |
| STOCKPILOT_WORKER_POLL_INTERVAL_MS, STOCKPILOT_WORKER_BATCH_SIZE | Poll frequency and work per cycle. Defaults are 1000 and 10. |
| STOCKPILOT_WORKER_MAX_ATTEMPTS, STOCKPILOT_WORKER_INITIAL_RETRY_DELAY_MS, STOCKPILOT_WORKER_LEASE_DURATION_MS | Retry defaults are 3 attempts, 1000 ms initial backoff, and a 30000 ms lease. Keep SMTP timeouts shorter than the lease. |
| SPRING_MAIL_HOST, SPRING_MAIL_PORT, SPRING_MAIL_USERNAME, SPRING_MAIL_PASSWORD | External SMTP host, TLS port, and secret credentials. STOCKPILOT_SMTP_HOST is an alternative host variable in prod. |
| STOCKPILOT_ALERT_FROM, STOCKPILOT_ALERT_RECIPIENT | Verified sender and intended alert inbox. |
| VITE_API_BASE_URL | Public HTTPS backend origin for the Render static site. Vite embeds this value when it builds the site. |

### Hosted verification checklist

Record the actual HTTPS site and API URLs and the deployed commit before testing. Use disposable test accounts and items in an approved staging database. Verify the React route refresh, health endpoint, and all three role logins. Check authentication failures, permissions, item CRUD, IN and OUT, MANAGER adjustment, insufficient stock, an idempotent replay, and worker completion. Cross the low-stock threshold and verify deduplication, external delivery, and manual retry after an approved SMTP failure simulation. Apply audit filters and check CSV contents. Compare inventory in two authenticated tabs and interrupt one stream to confirm recovery through REST. Inspect the public build and deployment logs for secrets without recording any credentials in the report.

Use a single backend instance initially so clients and the worker share the same in-memory SSE publisher. Check that the external proxy flushes events and tolerates the heartbeat and rotation behavior, including a cold start. Multiple instances would require a shared event mechanism or explicitly accepting that a browser can miss events until a REST refresh. [Render streaming guidance](https://render.com/articles/sse-vs-websockets-llm-streaming)

## Recovery and rollback

- Save the successful commit, image reference, configuration version, and database backup reference before a release. For an existing database, confirm the backup or point-in-time restore options on the selected plan and test restoring into a separate database first.
- If the new backend fails health checks, inspect startup logs for configuration or schema validation issues. On a regression, roll back the web service and static site to the last compatible versions. Preserve the signing key unless rotating it in response to an incident. Verify health, role access, queue progress, and SSE again after rollback. [Render rollbacks](https://render.com/docs/rollbacks)
- Keep schema changes compatible with both versions during the rollback window. The prod profile validates the schema. A rollback changes the application version. Database restoration is a separate decision requiring approval and an assessment of writes made since the backup.
- Let the service stop gracefully. If a worker dies mid-job, the persisted lease expires and the worker can recover the job. Never clear job rows just to recover a stuck deploy. Compare claim, lease, and job state before intervening. Stock processing is protected by transaction and terminal-state checks. SMTP can deliver more than once if the provider accepts mail before the worker records that outcome.

## AWS alternative

~~~mermaid
flowchart LR
    B[Browser] -->|HTTPS static assets| C[CloudFront]
    C -->|Origin access control| S[Private S3 bucket]
    B -->|HTTPS JSON CSV and SSE| L[Application Load Balancer]
    L --> F[ECS Fargate Spring Boot]
    F --> D[RDS PostgreSQL and job queue]
    F -->|Authenticated SMTP| E[Amazon SES]
    M[Secrets Manager] --> F
    F --> W[CloudWatch logs and alarms]
~~~

Use a private S3 bucket behind CloudFront and configure SPA routes to serve index.html. Use HTTPS at the ALB, private Fargate tasks and RDS subnets, and security groups that restrict database access to the task. Store credentials in Secrets Manager and grant the task execution role access only to the named secrets. Set the ALB idle timeout above the SSE heartbeat interval and verify reconnects during task replacement. Start with one task for the existing SSE design. Alarm on health, worker errors, and queue delays. SES requires a verified sender and may require production access before sending to unrestricted recipients. This option adds networking and operational control at the cost of more infrastructure and ongoing charges. [ECS IAM roles](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/ecs-iam-role-overview.html) · [ALB attributes](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/edit-load-balancer-attributes.html) · [SES production access](https://docs.aws.amazon.com/ses/latest/dg/request-production-access.html)
