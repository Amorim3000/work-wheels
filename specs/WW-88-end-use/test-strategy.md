> Status: Draft / Pending independent approval. Approver: none. Everything below is **planned**; vocabulary: designed / implemented / executed / approved / imported-to-Xray. Nothing is above "planned" today. The independent test design is in [test-design/](test-design/README.md) (78 scenarios, designed only; QA Manual §2.3: WW-88 is a critical story); this file only fixes levels, tools and risks. Oracle approval and the WW-95 split are open (see [traceability.md](traceability.md)).

# Test strategy: WW-88

## Levels and tools

| Level | What | Tool |
| --- | --- | --- |
| Unit (domain) | `ReturnTiming` (warnings, `returnBy`, boundaries), `NearestHubs` ordering and tie-breaks, `BlockedDecision`, trip transition guards | JUnit, jqwik properties, PIT on `booking.domain` |
| Contract | `parkAtReturn` against the real fleet implementation and an in-memory fake with the same table of cases; `Settlement.onTripEnded` idempotency; `TripLifecycle` hooks | JUnit + Testcontainers; one shared test class run against both fake and real |
| Integration | the end transaction on PostgreSQL: lock order, rollback, restart, tenant isolation (non-BYPASSRLS role), provider stub | Testcontainers `postgres:18-alpine`, Stripe stub of WW-87 (WireMock is test-scoped and exists only on the composed tree of WW-117; a dev/CI stub needs a separate process or image) |
| Concurrency | independent transactions with a synchronised start; forced lock orders by waiting on a blocked backend in `pg_stat_activity` (the technique of WW-105's `HubConcurrencyIT`) | Testcontainers |
| Acceptance | Gherkin at API level, tags `@REQ_WW-88 @AC1..@AC6 @RULE_BR10 …`, `@concurrency`, `@pending_po` for XD-22, `@TEST_TBD-new-split-of-WW-95` placeholders (QA appends `-<n>` per new Test, TD-20) until QA creates the Xray Tests (`xray-preflight.py` needs real keys before merge to `main`: every placeholder is renamed before the files move under `app/`) | Cucumber 8 |
| UI | end-of-trip journey with axe | Playwright |
| Exploratory | one charter at the checkpoint (QA Manual §5.6) | manual, independent tester |
| Load | not an SLO for the return; the hub-lock hold time is measured in the WW-84 run | k6 |

## Oracle ownership

Expected values come from the Product Specification and Jira, not from the implementation: BR10, BR11, BR24, D-06 numbers (10 + 15 = 25 minutes), P-2 examples (25 minutes late normal = 1 block; 26 minutes late with the extension = 1 block), 5-minute warning only above 15 minutes, hub 4 of 5 admits and 5 of 5 refuses (WW-105 oracle). The test designer is not the implementer; WW-95 (umbrella) is split by QA first.

## Planned risk areas, each with at least one test

| Area | Cases |
| --- | --- |
| Idempotency | second end request same hub: 200, one completion, one release row, one history entry; two simultaneous end requests; repeat after a `HUB_FULL` does not extend twice; repeat with another hub → 409 |
| Concurrency (BR11) | k free places and n > k simultaneous returns: exactly k accepted, occupancy never above capacity, others get `HUB_FULL` and an extension each; the winner/loser pair of AC3; 200 repeated runs; no deadlock |
| Capacity change during return | rule capacity lowered to occupancy against a return (both orders); physical capacity change; effective capacity read at the moment (rule set vs null); never over capacity |
| Return concurrent with relocation | relocation ticket of the same vehicle (stale origin) is not corrupted; in-use vehicle refused by relocation; vehicle with the transit marker refused by `parkAtReturn` without an exception |
| Return concurrent with a blocking ticket | ticket opened mid-trip, committed before the vehicle lock → maintenance; ticket waiting on the vehicle lock → vehicle available then maintenance; resolve mid-trip → available |
| Blocking fault | blocking and cosmetic ticket; blocking and cosmetic fault code; unknown code blocks; outbox lag (fault present, ticket absent); vehicle already `MAINTENANCE` stays so; `active` flag unchanged; future bookings reassigned after commit, and by the sweep when the event is lost |
| Isolation | other organization's hub, trip and vehicle: 404 with identical bodies; ownership by another employee of the same organization; two-organization test with a non-BYPASSRLS role on trip and ledger |
| Restart | kill the application between commit and the provider call: the `PENDING` release is sent after start, once; kill inside the transaction: nothing visible; extension survives restart |
| Provider failures | release refused, timeout, 5xx, unknown outcome, slow provider (30 s): return stays 200 and fast; ledger `PENDING`; **a failed release attempt is retried with the same key until it succeeds: exactly one effective release, never a second ledger row or a second cancellation**; billing's SLO7 suite (100 forced retries/timeouts → 0 duplicates) is reused, not rewritten |
| Hand-off | `onTripEnded` twice, one release; `NOTHING_HELD` raises the metric and does not block; facts include the extension flag; `markOverdue` twice → one transition; return vs `markOverdue` in both orders; return of an `OVERDUE` trip |
| Warnings | 15-minute booking (none at −5), 16-minute (shown), exactly −5, exactly planned end, exactly `returnBy`, one minute later; extension changes `returnBy` by 15; clock injected; time zone offsets preserved |
| Alternatives | ordering by distance, ties by name then id, max 3, excludes the refused hub, only same organization and free places, empty list possible, determinism across runs |
| Locks | an assertion helper reading `pg_locks` / lock-wait order: no maintenance advisory lock taken during the end; no organization lock; booking → trip → vehicle → hub → ledger order; lock timeout answers 503 `BOOKING_BUSY`; optimistic conflict answers 409 `VEHICLE_BUSY` |
| No second capacity rule | ArchUnit: classes of `booking` and the return path never read `HubView.effectiveCapacity()` / `currentCount()` except in the alternatives class; contract test counts `admitVehicle` calls (exactly one per attempt) |
| Hand-off to reports | boundaries of `completedBetween`, recovered excluded, no duplicates after a repeated end |

## Oracle bounds to approve

The test designer flagged invented numbers (informational, not gates, until QA approves them): 5 s for reassignment after a return into maintenance (replace with a real SLO), 2 s for a slow provider (SC-005 says only "not delayed"), 50 and 20 race rounds. QA approves or replaces them before the tests are written.

## Quality gates planned

jqwik property: for any sequence of returns and capacity changes on one hub, occupancy ≤ effective capacity. PIT on `booking.domain` return rules: goal at least 80% for critical Java modules (team objective, QA Manual §3.3, not a Sonar threshold), every survivor classified, thresholds never changed to pass. PICT for the refusal matrix: pairwise plus order 3 for the high-risk triples (as `test-design/return-matrix.pict`), measured as feasible tuple coverage (covered/total) with model, generated cases, seed and results kept (hub: ok/full/unknown/other org × trip: active/completed/overdue/recovered/starting × vehicle: blocked/free/maintenance). Playwright + axe: warning banner and full-hub panel, keyboard only, no colour-only meaning.

## `@wip`, RED and skipped tests

`@wip` is only for scenarios of stories not yet built (reported skipped, never passed). RED is a separate commit on the PR branch and the PR head must be green. At acceptance no mandatory scenario may stay `@wip` or `@Disabled` (a missing or unexpectedly skipped mandatory test blocks acceptance, QA Manual §5.1).

## Evidence rules

No claim of execution. Fixtures are synthetic. A merge, stub tests or a recorded test-mode run are not acceptance; PO acceptance is separate (QA Manual §2.3).

## Dependencies for running these tests

WW-105 code (PR #109), WW-87 trip and ledger tables and the provider stub, WW-30 reassignment and clock, `parkAtReturn` in fleet.
