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

## Entry 2 — Movement requests accepted coerced JSON values

The first Milestone 3 implementation rejected decimal quantities but relied on Jackson's defaults for movement types, directions, and text. A focused API test returned 201 for four malformed requests. Numeric ordinals selected a type or direction, and Jackson converted boolean and numeric values into reason or reference text.

Movement enums now accept their names explicitly, and the request DTO checks the original JSON token for text fields. These rules are local to the movement API. The same tests now expect 400 and verify that no movement is written.

## Entry 3 — SMTP downtime affected inventory health

Adding Spring Boot Mail automatically added an SMTP check to the public health endpoint. The Milestone 5 test run returned 503 from `/actuator/health` when Mailpit was stopped, even though PostgreSQL and the inventory API were available.

Disabled the SMTP health contributor to keep the inventory health check independent of email delivery. Notification jobs still track and retry delivery failures. The existing health test remains part of the regression suite.
