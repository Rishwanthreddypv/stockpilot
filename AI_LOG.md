# AI_LOG.md — StockPilot

## Purpose

This document records mistakes, incorrect assumptions, or incomplete suggestions made by AI tools during the development of StockPilot, along with how they were identified and corrected.

The purpose is to demonstrate that AI-generated suggestions were reviewed, tested, and verified rather than accepted blindly.

---

## Entry 1 — Spring Security Authentication Complicated Item API Testing

**Milestone:** 2 — Item Management  
**Area:** Spring Security, REST APIs, Postman  
**AI Tool:** ChatGPT / Codex

### 1. What AI suggested

During the initial project setup, AI recommended including Spring Security even though JWT authentication had not yet been implemented.

When Item CRUD testing began, AI initially suggested using Spring Boot's automatically generated password with HTTP Basic authentication in Postman.

### 2. What went wrong

The Postman collection repeatedly returned `401 Unauthorized`, preventing Item CRUD tests from running successfully.

The troubleshooting also became unnecessarily complicated because AI initially focused on Postman variables and authentication headers rather than separating business functionality testing from security implementation.

Additionally, Spring Boot generated a new temporary password when the application restarted, causing previously configured credentials to become outdated.

### 3. How I identified the problem

I inspected the Spring Boot logs and Postman responses.

I also tested `GET /api/items` using PowerShell with Basic authentication, which returned `200 OK`.

This confirmed that the backend was accessible and helped isolate the problem to authentication configuration rather than PostgreSQL or the Item API implementation.

### 4. How I corrected it

I adopted a development-only Spring Security configuration that permits unauthenticated access to Item APIs during local development.

I ran the application using the `dev` profile and configured the Postman collection to use `No Auth`.

After this change, the Postman collection completed successfully with **33 passing assertions**.

The development security exception must remain restricted to local testing. The final application will use JWT authentication and role-based authorization.

### 5. What I learned

- Adding Spring Security automatically protects API endpoints unless the security configuration specifies otherwise.
- HTTP `401 Unauthorized` indicates an authentication problem, not necessarily a failure in business logic or database connectivity.
- Spring Boot's generated development password can change after an application restart.
- Development-only security configurations can help isolate functional testing, but they must never be enabled in production.
- AI recommendations should be verified against actual application logs, API responses, and test results.

**Final Outcome:** Resolved — 33 Postman assertions passed.

---


## Entry 2 — SMTP downtime affected inventory health

Adding Spring Boot Mail automatically added an SMTP check to the public health endpoint. The Milestone 5 test run returned 503 from `/actuator/health` when Mailpit was stopped, even though PostgreSQL and the inventory API were available.

Disabled the SMTP health contributor to keep the inventory health check independent of email delivery. Notification jobs still track and retry delivery failures. The existing health test remains part of the regression suite.

# Milestone 6 — AI Assistance Log

## Entry 1: Incompatible PowerShell Command for JWT Secret Generation

**Task:** Configure the JWT signing secret required to start StockPilot.

**AI suggestion:** The AI initially suggested using:

```powershell
[System.Security.Cryptography.RandomNumberGenerator]::Fill($key)
```

**Problem encountered:** PowerShell reported that `RandomNumberGenerator` did not contain a method named `Fill`. The command was incompatible with the Windows PowerShell/.NET environment being used.

**How I identified the problem:** I executed the command and examined the `MethodNotFound` error.

**Correction:** I used the compatible `RandomNumberGenerator.Create()` and `GetBytes()` methods to generate 32 cryptographically secure random bytes, then converted them to Base64.

**What I learned:** AI-generated commands may depend on specific runtime versions. Cryptographic configuration must be compatible with the actual execution environment, and a failed random-number generation command must not be treated as producing a valid secret.

---

## Entry 2: Missing ADMIN Bootstrap Enable Flag

**Task:** Initialize the first ADMIN account for JWT authentication testing.

**AI suggestion:** The AI initially instructed me to configure the ADMIN email, name, and password, but omitted the bootstrap enable flag.

**Problem encountered:** Spring Boot started successfully, but ADMIN login returned `401 INVALID_CREDENTIALS`. A PostgreSQL query confirmed that the `app_users` table contained no users.

**How I identified the problem:** I checked the database and reviewed the project's README configuration documentation.

The README specified:

```properties
STOCKPILOT_ADMIN_ENABLED=false
```

The bootstrap feature was disabled by default.

**Correction:** I explicitly configured:

```powershell
$env:STOCKPILOT_ADMIN_ENABLED = 'true'
```

I then supplied the initial ADMIN credentials and restarted Spring Boot. The ADMIN account was created, and login returned `200 OK`.

**What I learned:** Authentication errors can be caused by missing account initialization rather than incorrect credentials. AI recommendations must be checked against the application's actual configuration and documentation.

---

## Entry 3: Incorrect Assertions in the AI-Generated Postman Collection

**Task:** Verify JWT authentication and role-based authorization using the Milestone 6 Postman collection.

**AI-generated mistakes:**

1. The health-check test assumed that all JSON responses use `application/json`.
2. The item retrieval test compared a string item ID with a numeric item ID.

**Problem encountered:** The first collection run produced 58 passing assertions and 2 failing assertions.

The Spring Boot Actuator health endpoint returned a vendor-specific JSON content type:

```text
application/vnd.spring-boot.actuator.v3+json
```

The item retrieval test also failed because JavaScript distinguished between the string `"12"` and the number `12`.

**How I identified the problem:** I inspected the Postman Runner's failed assertions and compared them with the actual HTTP responses.

**Correction:**

- Updated the health-check assertion to accept JSON-compatible media types ending in `+json`.
- Converted both item IDs to strings before comparing them.

**What I learned:** Automated tests can fail because of incorrect test assumptions even when the API behaves correctly. Tests should validate the intended API contract without imposing unnecessary formatting or type assumptions.

---

## Entry 4: Reusing Test Data Across Postman Collection Runs

**Task:** Rerun the complete security collection after correcting the assertions.

**AI-generated limitation:** The collection retained generated test variables between runs instead of always creating a fresh test dataset.

**Problem encountered:** A subsequent run produced 42 passing and 18 failing assertions. The retained variables caused the collection to reuse previously generated account details, inventory identifiers, and idempotency keys.

**How I identified the problem:** I reviewed the collection variables and recognized that the same test data was being reused.

**Correction:** I cleared the generated test variables while preserving the base URL and ADMIN credentials. The collection then generated fresh test data.

**Final result:** All 60 Postman assertions passed.

**What I learned:** Repeatable API testing requires proper test-data isolation. A collection should generate unique data for each run or explicitly clean up its previous data to avoid conflicts with database uniqueness constraints and idempotency rules.

---

## Milestone 6 Verification Summary

- JWT-based ADMIN login: Verified.
- ADMIN, STAFF, and MANAGER role-based permissions: Verified through Postman.
- Missing and invalid JWT handling: Verified.
- Unauthorized and forbidden API access: Verified.
- AI-generated Postman assertions: Corrected.
- Postman collection rerun issues: Resolved.
- Final Postman result: **60 assertions passed, 0 failed**.

**Conclusion:** AI assisted with implementation guidance, security configuration, and automated test generation. However, practical verification exposed environment incompatibilities, incomplete setup instructions, and inaccurate test assumptions. These issues were corrected through debugging, documentation review, database inspection, and repeated Postman execution. The final security workflow was validated rather than relying solely on AI-generated output.

---

## Milestone 7: React test setup

The first frontend test run passed eight tests and failed two. The tests used exact label text for Mantine inputs that also render a required-field marker. Test cleanup also removed the shared `ResizeObserver` stub after the first test. Matching the rendered field names and restoring the stub before each test brought the suite to ten passing tests.

The first live test created an item, then reported a connection error when loading the inventory. Node Fetch received jsdom's abort signal from the query. The live test now forwards aborts through a Node signal and waits for the dialog data before asserting. The three-role workflow passed against Spring Boot and PostgreSQL.

---

## Milestone 8: SSE test compilation and existing fixtures

The first SSE test compile failed because the mock response text method declares a checked encoding exception. The test now decodes the response bytes with UTF-8. The next full run passed the SSE tests but exposed a missing event-publisher mock in three existing item-service tests. Supplying the constructor dependency fixed the fixture without changing the original assertions.

---

## Milestone 9 verification corrections

The first alert component test run looked for enum text in uppercase. StockPilot renders title-case badge labels, and the hidden filter options include uppercase values. The tests now assert on the visible badge within the alert table.

The first browser run filled the searchable item field without opening the picker explicitly. The movement and retry tests waited on a detached or unavailable option. The helper now opens the picker, types the SKU, and verifies the selected value. The SMTP fault window ends as soon as the real worker records the failure, before the test continues with browser interactions.

The first CSV response implementation used a servlet PrintWriter, which suppresses write errors. The export now uses a buffered UTF-8 stream writer so server-side processing can stop if the download disconnects.

Under the combined verification workload, the CSV component test restored its browser URL mock before the download cleanup ran. It now verifies the revoke call before teardown. The multi-page SSE interaction test also needed a longer test deadline under that workload. Its authentication, connection-count, and cleanup assertions are unchanged.
