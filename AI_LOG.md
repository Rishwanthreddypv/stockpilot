
# AI Assistance Log — StockPilot

## Purpose

This document records five significant challenges encountered during StockPilot development, testing, and deployment. It explains how AI-assisted guidance was evaluated against actual logs, source code, and test results.

## 1. Local Mailpit SMTP Port Mismatch

**Task:** Test low-stock email notifications locally using Spring Boot and Mailpit.

**Problem:** The application was configured to connect to `localhost:1025`, while the Docker Mailpit container exposed SMTP on host port `11026`. Spring Boot also started before Mailpit was available, causing notification delivery failures.

**AI Assistance:** AI helped distinguish between the container's internal SMTP port and the port exposed to Windows.

**Correction:** Configured the local Spring Boot process to connect to `127.0.0.1:11026` and used the existing failed-notification retry functionality.

**Lesson Learned:** Docker container ports and host ports are different. External service availability must be verified independently of application startup.

## 2. Render PostgreSQL Schema Validation Failure

**Task:** Deploy the updated backend to Render.

**Problem:** Deployment failed with:

`Schema validation: missing column [initiator_email] in table [low_stock_alerts]`

Local development used Hibernate schema updates, but production used `ddl-auto=validate`, which does not create missing columns.

**AI Assistance:** AI helped interpret the Hibernate exception and identify the required schema change. We checked the actual Java entity mapping before preparing SQL.

**Correction:** Added the nullable `initiator_email VARCHAR(254)` column to Render PostgreSQL without deleting existing records.

**Verification:** The database correction succeeded.

**Lesson Learned:** Production database changes require controlled schema migrations. Successful local execution does not guarantee schema compatibility after deployment.

## 3. Playwright End-to-End Test Failures

**Task:** Automate critical inventory movement and alert workflows.

**Problem:** Some browser tests failed when attempting to select items from a searchable Mantine component. The automation tried interacting with an option before the picker was properly opened or available.

**AI Assistance:** AI-assisted test generation initially made assumptions about how the searchable component behaved. Browser test failures revealed that the interaction sequence was incorrect.

**Correction:** Updated the test helper to open the item picker, enter the SKU, wait for the matching option, and confirm the selected item. Adjusted asynchronous test synchronization where necessary.

**Lesson Learned:** Reliable E2E tests must interact with the UI as users do. Waiting for visible and actionable elements is more reliable than assuming elements are immediately available.

## 4. Redundant SonarQube GitHub Actions Workflow

**Task:** Maintain automated code quality verification and deployment checks.

**Problem:** The repository contained a custom SonarQube workflow requiring a local Windows self-hosted runner. GitHub Actions remained queued when the runner was offline, even though SonarQube Cloud was already performing code analysis.

**AI Assistance:** Investigation identified the difference between the custom local SonarQube workflow and the independent SonarQube Cloud integration.

**Correction:** Removed the redundant `.github/workflows/sonarqube.yml` workflow while preserving backend CI, frontend CI, SonarQube Cloud, and existing quality settings.

**Lesson Learned:** Duplicate CI workflows add unnecessary maintenance and infrastructure dependencies. Automated pipelines should minimize redundant checks and avoid depending on developer machines when equivalent cloud-based checks are available.

## 5. PIT Mutation Testing Timeout

**Task:** Evaluate the effectiveness of StockPilot's JUnit tests using PIT mutation testing.

**Problem:** PIT encountered `Minion exited abnormally due to TIMED_OUT` during a long-running mutation analysis under Java 27. Some Minion JVMs remained alive after their parent processes exited.

**AI Assistance:** Initial investigation considered whether StockPilot's tests leaked executor threads. Further inspection of Java thread dumps and PIT 1.31.1 bytecode identified PIT's internal timeout executor as the strongest explanation for the lingering non-daemon thread.

**Correction / Investigation:** Examined the Minion processes, thread states, test executor cleanup, and PIT settings. Switched local Maven execution to Java 21 to match CI. The initial Java 21 attempt reported 60 baseline tests that did not pass; a subsequent verbose mutation run progressed and produced `KILLED` and `SURVIVED` results.

**Verification:** A complete successful result for the latest PIT run had not yet been established at the time of this log.

**Lesson Learned:** Mutation testing measures the strength of existing tests, but its execution depends on test stability, Java compatibility, and the mutation-testing framework itself. Tool-related failures should be investigated before changing production code or weakening quality thresholds.

---

## Conclusion

AI assistance helped diagnose configuration mistakes, interpret complex logs, improve automated tests, and simplify infrastructure. However, AI-generated recommendations were not treated as automatically correct. Solutions were checked against real application behavior, test output, database mappings, and deployment evidence.

These experiences reinforced the importance of **independent verification, controlled changes, reproducible testing, and preserving existing application functionality**.
