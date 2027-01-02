# Backend coverage review

Both measurements used a clean Maven verification run on Java 21 against a disposable PostgreSQL 18 test database. The application code and JaCoCo scope were the same for both runs.

| Metric | Baseline | Final | Change |
| --- | ---: | ---: | ---: |
| Line coverage | 989 / 1,115 (88.70%) | 1,103 / 1,115 (98.92%) | +10.22 percentage points |
| Branch coverage | 292 / 377 (77.45%) | 370 / 377 (98.14%) | +20.69 percentage points |
| Tests passed | 145 | 203 | +58 |

The final run reported zero failures, errors, or skips. The existing JaCoCo gate passed. The most significant additions exercise Mailpit HTTP notification failures, SSE cleanup and authorization, job recovery, movement validation and rollback, and credential redaction.

[Baseline JaCoCo report](../target/coverage-before/index.html) · [Final JaCoCo report](../target/site/jacoco/index.html) · [Maven verification log](../target/coverage-review.log)

## What remains uncovered

| Code | Missed lines | Missed branches | Review explanation |
| --- | ---: | ---: | --- |
| `StockEventStream` | 5 | 3 | The suite exercises disconnect cleanup, send failures, connection limits, and permission changes. The remaining outcomes depend on a client closing after a broadcast snapshot, a heartbeat observing an expired deadline, or the executor rejecting a send. A test that controls the clock and executor would make those cases reproducible. |
| `MovementRequest` | 2 | 0 | The HTTP tests verify that wrong JSON types return 400. In both deserializers Jackson throws from `reportInputMismatch` before the return instruction executes, so JaCoCo can still mark these lines missed. [JaCoCo control-flow analysis](https://www.jacoco.org/jacoco/trunk/doc/flow.html#additional-probes) |
| `StockpilotApplication` | 2 | 0 | Spring integration tests load the application context. They do not call the two-line command-line entry point, which would start another application instance. |
| `MovementFingerprint` | 2 | 0 | Fingerprinting runs in the tests. The uncovered path handles a Java runtime where the required SHA-256 implementation is unavailable. Simulating that requires a provider fault and does not add coverage of a normal movement request. |
| `GlobalExceptionHandler` | 1 | 1 | Tests cover invalid request inputs. The remaining branch logs a server-side method return-value validation failure, which would need a fixture that deliberately returns an invalid value. |
| `MailAlertNotifier` | 0 | 1 | Loopback SMTP tests cover authentication, transient rejection, and permanent rejection. One outcome in the nested recipient-error check still needs a representative Jakarta Mail fixture. |
| `BackgroundJob` and `StockMovement` | 0 | 2 | The recovery tests cover the surrounding workflows. The remaining branches are the non-processing job outcome and the short-circuit path for a failed movement. Both are suitable for focused tests if these paths change. |
| **Total** | **12** | **7** | **1.08% of lines and 1.86% of branches remain uncovered.** |

## Suggested review summary

> I raised backend coverage from 88.70% to 98.92% for lines and from 77.45% to 98.14% for branches. All 203 tests passed with the same coverage rules. The remaining gaps are documented individually. They include SSE cases that need controlled timing, rare framework and runtime failures, and a few predicate outcomes we can still test. Two missed lines already have HTTP tests for the observable error because Jackson throws before those lines can return.
