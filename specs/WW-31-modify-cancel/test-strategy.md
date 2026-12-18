> Status: **Draft / Pending independent approval.** Approver: none. Test status vocabulary: designed / implemented / executed / approved / imported-to-Xray. The plan below is kept as written; what actually ran is in [handoff.md](handoff.md). Differences: acceptance is mostly JUnit HTTP tests (`ChangeAndCancelBookingIT`) plus one Cucumber feature; races run 100 rounds, not 1,000; PIT, PICT generation, jqwik properties of the new operations and an OpenAPI test were not run. Original note: everything below is at most **planned** (not even designed in detail); the scenario and oracle matrix (85 scenarios, 14 proposed Tests) is in [test-design/](test-design/README.md), written independently and designed only.

# Test strategy: WW-31

## Levels and tools

| Level | Tool | Covers |
|---|---|---|
| Unit | JUnit, jqwik | `Booking.cancel`, `Booking.reschedule`: states, boundaries (start strictly future, 30 days, 120/121 min); property: any sequence of create/change/cancel keeps no overlap and quota ≤ effective |
| Mutation | PIT on `booking.domain` | goal at least 80% for critical Java modules (team objective, not a Sonar threshold); every survivor classified; thresholds never changed to pass |
| Integration | Testcontainers PostgreSQL, real RLS role (not superuser, not BYPASSRLS) | SQL, exclusion constraint, lock behaviour, two-organization 404 |
| Concurrency | Testcontainers, independent transactions, synchronised start (latch), loop N times, assert committed rows and codes, never only HTTP counts | see table below |
| Acceptance | Cucumber, `@REQ_WW-31 @TEST_<key>` | one feature per AC (`booking/booking-cancel.feature`, `booking/booking-change.feature`, planned) |
| Contract | ArchUnit, `OptionalPortWiringIT`, OpenAPI | port bean, module boundaries, Problem schema |
| Pairwise + triples | PICT model for the change refusal matrix (overlap, quota, max duration, horizon, state, role), order 3 for the block Actor, State, Quota, Vehicle (`change-matrix.pict`) | model, generated cases, seed and results kept; independent measure of feasible tuple coverage (covered/total) reported |
| UI / k6 | none planned | UI out of scope (Q17); no SLO for these routes |

## Concurrency plan (each runs ≥ 1,000 iterations; fail on any 40P01, any invariant violation, any exception other than a contract refusal)

| Id | Race | Expected | Oracle (database after run) |
|---|---|---|---|
| C1 | **double cancel**: N=50 parallel cancels of one booking | 1 transition, 49 replays, all 200 | one `status_changed_at`; `version` +1; usage down by 1; vehicle release effect once; no ledger rows |
| C2 | double cancel with a colleague booking the freed slot in between | colleague's booking and vehicle state untouched | colleague row `CONFIRMED`, vehicle state unchanged |
| C3 | **cancel vs start** (WW-87, after it exists) | exactly one of: booking `CANCELLED` and start refused; or trip `IN_PROGRESS` and cancel 409 | never `CANCELLED` with trip `IN_PROGRESS`; no held deposit on a cancelled booking |
| C4 | cancel vs no-show job at the deadline | one of `CANCELLED` / `RELEASED` | single terminal status |
| C5 | **change vs create** on the same last vehicle and slot | one accepted, other `OVERLAP`/`QUOTA_EXCEEDED` | 0 overlaps; department simultaneity ≤ quota |
| C6 | change vs create in the same department at the last quota slot | exactly one | simultaneity ≤ quota |
| C7 | **change vs quota change** (WW-23 lowers the quota) | serialised; judged by the first committed quota; existing bookings kept | simultaneity respects the quota in force when each commit happened |
| C8 | **cancel vs create deadlock hunt** (I1 regression) | no deadlock | no 40P01; counter `exclusion_violations` = 0 |
| C9 | change vs change, change vs cancel on one booking | serialised; `BOOKING_VERSION_CONFLICT` only when `version` was sent | one final state, `version` consistent |
| C10 | port batch cancel vs create/cancel on the same vehicles (I2) | no deadlock; count correct; repeat returns 0 | all `CANCELLED` once |
| C11 | cancel or change vs reassignment (swap) of the same booking | serialised; reassignment `SKIPPED` after cancel | one vehicle per booking |
| C12 | change vs window-opening job at `start_at` | job sees the new start and does not reserve, or reserves before the change is refused with `BOOKING_WINDOW_OPEN` | vehicle RESERVED only for a booking whose window is open |
| C13 | cancel vs ticket open on the vehicle; cancel vs relocation start | cancel always succeeds; relocation refused while the booking exists | vehicle state consistent |
| C14 | cancel with `STARTING` trip and hold in flight (R15; after WW-87, with the Stripe stub) | booking `CANCELLED`, trip `START_FAILED`, hold voided once, including a hold that reaches `SUCCEEDED` after the cancel | `UNIQUE(trip_id, kind)` holds; one PaymentIntent in the stub log, cancelled once |

The concurrency cases of `test-design/concurrency-and-isolation.md` (its own numbering) supersede this list where they differ; this list is the planning input.

## Oracle ownership

Checkpoint 1 (QA Manual §2.3): the Product Owner approves spec.md and plan.md; QA approves the test oracles; the AI author, the story assignee approving their own proposals, and the co-preparing developer do not count as approval. Who the independent Product Owner is: pending.

The independent test designer defines expected values from the spec and the Product Specification, not from the implementation. QA approves the oracles before implementation (QA Manual §2.3). WW-31 is not labelled critical-feature in Jira, but it reuses the critical WW-30 core: recommendation to QA, treat C1–C8 as critical-level. Implementers must not edit approved oracles.

## Risks that need real PostgreSQL, not mocks

lock waits and ordering, the exclusion constraint behaviour on concurrent `UPDATE`/`INSERT`, RLS with the application role, READ COMMITTED visibility of an uncommitted cancel to a concurrent create, the `FOR SHARE` / `FOR UPDATE` interplay of account and department rows.

## Skipped tests and RED commits

`@wip` only for scenarios of stories not yet built; no `@wip` or `@Disabled` on a mandatory scenario at the final revision. RED is a separate commit on the PR branch and the PR head must be green. Tags: `@TEST_TBD-new-split-of-WW-46-<n>` placeholders exist only in `test-design/`; QA creates the real Tests and every tag is renamed before the files move under `app/` (`xray-preflight.py` accepts only real keys).

## Restart and isolation

Cancel and change keep no in-memory state; a restart between request and response is covered by replay tests (cancel replay 200, PATCH replay no-op). Test data: synthetic dataset only; each test owns its organization.

## Planned for later sessions

Re-approval of the oracles listed in `test-design/README.md`, executable Gherkin files, Xray Tests (split of WW-46), execution evidence, Stripe stub scenarios for C14.
