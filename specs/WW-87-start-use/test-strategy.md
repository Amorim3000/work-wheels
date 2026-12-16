> Status: **Draft / Pending independent approval.** Test levels and tools are **planned**; the scenarios and oracles are **designed** in `test-design/`; nothing is implemented, executed, approved or imported to Xray. `test-design/` is written by an independent designer (designed, not executed). QA approves the oracles before implementation (QA Manual §2.3, D16: independent test design for critical features).

# Test strategy — WW-87

## Levels and tools
| Level | Tool | Used for |
|---|---|---|
| Unit (domain, no Spring) | JUnit 5, jqwik | `HoldProtocol` and ledger transitions, `Trip` transitions, usability predicate (19/20, stale, unknown), key derivation, deadline window arithmetic (half-open) |
| Contract | JUnit + stub | `Deposits`, `StripeClient`, fleet methods, `TripReads` predicate |
| API acceptance | Cucumber (`@REQ_WW-87`, `@AC<n>`, `@TEST_TBD-new-split-of-WW-94-<n>` placeholders until QA creates the Xray Tests; see Tags below), Spring + Testcontainers PostgreSQL 18 | AC1–AC8 |
| Integration, concurrency, recovery | Testcontainers PostgreSQL, independent transactions, barriers/latches, injected `Clock`, WireMock Stripe stub, second application context for restart | races, SLO7, crash points |
| Stripe test mode | opt-in tag, a person's own test key | stub parity (S4, S14, S20, S21) |
| E2E | Playwright + axe | start flow (confirmed booking and immediate use), pending/refused messages, no secret in the DOM |
| Architecture | ArchUnit | `booking`/`billing` layering, no Spring in domain, `billing` does not import `booking`, application does not import adapters |
| Mutation | PIT on `HoldProtocol` and the usability predicate; goal at least 80% for critical Java modules (team objective, not a Sonar threshold); every survivor classified; thresholds never changed to pass | |
| Combinatorial | PICT `test-design/start-eligibility.pict`: pairwise over all factors plus order 3 over (caller, time, reading) and (reading, vehicle state, alternative); measure feasible tuple coverage (covered/total) independently; keep model, generated cases, seed and results | |
| Performance | none required for this story; start latency is not an SLO. Hold-time of Tx1/Tx2 measured (< 20 ms target) | |

## Oracle ownership
- Business oracles (what must happen) come from the official sources, not from the implementation: Jira AC, BR4/BR5/BR12/BR14/BR20/BR21, Table 3.8, ADR 0020, D-02/D-03/D-08/D-16/P-3/P-4/P-5. QA approves them first.
- Stripe-behaviour oracles come from the documentation record (`research.md` A) and, once run, from test mode; never from our own stub alone. The ledger status names are not an oracle (no source defines the set): tests check "final" versus `PENDING`.
- Database invariants (plan, ledger contract) are SQL queries run after every concurrent or recovery test.

## Concurrency, restart and failure catalogue
The catalogue (20 concurrency cases C-01..C-20, 11 global invariants, failure-injection matrix, restart points, SLO7 protocol, isolation cases) is the independent designer's: [test-design/concurrency-and-isolation.md](test-design/concurrency-and-isolation.md); properties, metamorphic relations and mutation targets: [test-design/properties-and-models.md](test-design/properties-and-models.md). Real PostgreSQL, independent transactions, barriers and latches, never sleeps; assert committed rows, ledger rows, stub log and final states, not only HTTP codes. This file adds only what the later spec fixes introduced and the design does not yet name:

| Added check | Oracle |
|---|---|
| Stale `executeHold` (lease taken over) | writes nothing, sends nothing; ledger and stub unchanged |
| No `confirm` once a release row exists; release committed just after the check | no funds held at the end; one cancel executed |
| `requestRelease` in every hold state, twice | outcomes `QUEUED`/`ALREADY_QUEUED`/`NOTHING_HELD`; the hold row is never modified |
| Cancel or deactivation between `create` sent and answered (SLO7 oracle) | no funds held, one release; QA to confirm the held-`create` variant exists among A8c.06/A8c.08, C-10, C-11 |
| Swap restarts | full rollback, `reassignBooking` with no lock held, at most 2 restarts, then `409 VEHICLE_UNAVAILABLE` with no trip and no ledger row |
| Jobs under forced row level security (clock, reconciler) | two organizations, no web scope: both found, each processed under its own scope |
| Bulkhead, per-subject limit, attempt cap | no Stripe call when full; 429; `START_ATTEMPTS_EXHAUSTED` |
| `BOOKING_BUSY` on `lock_timeout` and on deadlock | 503 with `Retry-After: 1` |

Cases that need other stories are tagged `@needs_WW-nn` in the feature (WW-30, -31, -33, -28, -88) and run only when that story exists; every step in the feature is new (the only existing step file covers vehicle registration).

## Boundary and refusal cases (Cucumber outlines)
Battery 19 refused / 20 accepted (per-organization minimum, not the global `lowBattery`); no telemetry; telemetry at the staleness limit (whether equal is fresh is pending PO; the BR5 interval is not in the sources) and one unit above; start at `start_at − 1 ms`, `start_at`, deadline − 1 ms, deadline; previous trip not returned (vehicle `IN_USE` or elsewhere); no alternative vehicle (no ledger row, the stub received zero requests); immediate use with duration max and max + 1 (`MAX_DURATION`); a range blocked only by the buffer (`OVERLAP`).

## What is deliberately not tested here
End of trip, release at return, overtime, capture (WW-88/WW-118); booking creation rules (WW-30); UI visual design beyond the start flow; Stripe live mode.

## Tags, `@wip` and RED-first
- Xray placeholders `@TEST_TBD-new-split-of-WW-94-<n>` are test-design only. `xray-preflight.py` accepts only real keys, one per scenario, so QA renames every tag to the key it creates before the file is copied under `app/`; no scenario enters the executable suite with a placeholder (task T056).
- `@wip` only for scenarios of stories not yet built (`@needs_WW-nn`); no `@wip` or `@Disabled` on a mandatory scenario at the final revision.
- RED is a separate commit on the PR branch; the PR head is green.

## Status vocabulary
Levels and tools: planned. Scenarios and oracles in `test-design/`: designed. `implemented`/`executed` only after implementation; `approved` only by QA; `imported-to-Xray` only after import.
