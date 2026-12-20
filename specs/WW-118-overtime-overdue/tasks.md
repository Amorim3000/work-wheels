# Tasks: WW-118 — Overtime charges and overdue trips

**Plan:** [plan.md](plan.md) | Written 2026-12-18 by Claude Code at Nuno's request. `[HUMAN]` tasks are done by a person; nothing below Phase 0 starts before Phase 0 is done.

## Phase 0 — Agreement
- [x] T001 Spec drafted and updated with the PO decisions of 17 Dec and Francisco's review of 18 Dec.
- [x] T002 Plan and tasks drafted against #162 at `f0273984`.
- [ ] T003 [HUMAN, PO] Approve the spec and this plan. PO decisions in #175 (19 Dec). Afonso's review of 20 Dec (#181, changes requested): formal approval after the review's corrections.
- [ ] T004 [HUMAN, not the implementer] Independent test design (critical feature, D16): oracle values for US1–US4, reviewed by Afonso as the Jira says. Afonso's review of 20 Dec: the human D16 check stays open; his AI-assisted review does not certify it.
- [ ] T005 [HUMAN] Split the umbrella Xray Test WW-122 into the per-criterion Tests of the spec and add the keys here.
- [x] T006 [HUMAN, Afonso] Confirm Q-01 (`fullHubExtensionAt`) and Q-07 (`recoverFromTrip`) for WW-88. Confirmed by Afonso in #175 on 19 Dec (Q-01: `Instant fullHubExtensionAt`; Q-07: `recoverFromTrip` with the FR-010 safeguards).
- [x] T007 Wait for #162 (WW-87/88) and #154 (WW-28 GPS) on `main`. Both merged; spec and plan rechecked against `main` at `2691e726` on 19 Dec.

## Phase 1 — Slice 1: overtime at the end of a trip (US1, US2.1)
- [x] T010 `billing.domain.OvertimePolicy` with every spec example, the exact boundary, a 1 ms delay, D ≤ G and an early return; jqwik property of SC-002; PIT on `billing.domain`.
- [x] T011 `TripEndFacts`: `fullHubExtensionAt`, `overdueThreshold`, `overtimeStoppedAt` (one small commit touching WW-88's code, for Afonso to review on its own).
- [x] T012 `Settlement.onTripEnded` records the `OVERTIME` intent (> 0 only, key `trip:<id>:OVERTIME`) in the end transaction; IT with the Stripe stub (accept, refuse, time out); no row for 0 blocks.
- [x] T013 Reconciler executes `OVERTIME` after commit with the stable key; IT for retry after a provider error.
- [x] T014 Cucumber scenarios for US1 and US2.1 (`@REQ_WW-118`, one `@TEST_` each).

## Phase 2 — Slice 2: overdue job and recovery ticket (US2.2–US2.5, US4.1–US4.4)
- [x] T020 Migration: `trip.overtime_stopped_at`, `trip.deposit_outcome`, `maintenance_ticket.trip_id` and the unique partial index; `FlywayUpgradeIT` updated; RLS IT with the application role.
- [x] T021 `TripReads.overdueCandidates` applies the threshold in SQL before paging. Negative control: the new starvation test (250 not-yet-overdue trips, SC-006) fails on the current `findOverdue` query first.
- [x] T022 `MaintenanceApi.openRecoveryTicket` (system actor, P1, blocking, 4 h, correlated by trip id) and `firstFaultReportedBy`.
- [x] T023 `booking.application.OverdueJob` (every minute, injected clock, one candidate per transaction in its organization scope, lock order trip → vehicle → ticket); `Trip.recordOvertimeStop` set once from `LatestTelemetryQuery.stationaryProofAt`.
- [x] T024 Concurrency IT: the job run twice and on two threads gives one transition and one ticket (SC-005); a return and the job in the same second.
- [x] T025 A user return from `OVERDUE` closes the recovery ticket and records it in the ticket history (Q-03).
- [x] T026 Cucumber scenarios for US2 and US4.1–US4.4.

## Phase 3 — Slice 3: closure by the operator (US3, US4.5, US4.6)
- [x] T030 `TripLifecycle.closeAfterRecovery(tripId, closedAt, faultConfirmed)` sets `actualEnd`. Negative control: the test that asserts `actualEnd` fails on the current `Trip.closeAfterRecovery` first.
- [x] T031 `fleet.api.VehicleHubs.recoverFromTrip` with the conditions of FR-010; fleet ITs for the refused states, another organization, idempotency and one `TRIP_ENDED` transition.
- [x] T032 `Settlement.onTripRecovered`: `OVERTIME` at the cap plus exactly one of `DEPOSIT_CAPTURE` / `DEPOSIT_RELEASE`; `deposit_outcome` refuses the other kind (SC-007). Negative control: without the column check the exclusivity test fails.
- [x] T033 Reconciler executes `DEPOSIT_CAPTURE` after commit; IT with the stub.
- [x] T034 `POST /api/v1/trips/{id}/recovery`: security rule, 403/404/409, repeat; OpenAPI.
- [x] T035 Frontend: close an overdue trip from its recovery ticket, with the fault confirmation; vitest and a Playwright e2e with axe.
- [x] T036 Cucumber scenarios for US3, US4.5 and US4.6.

## Phase 4 — Evidence and hand-off
- [x] T040 SLO7 run: 100 forced faults and retries over end, closure and provider calls; 0 duplicates; negative control.
- [x] T041 `make verify` and `make e2e` on a fresh stack; record the results in `handoff.md`.
- [x] T042 AI log rows (author part only); PR with the AI assistance section.
- [ ] T043 [HUMAN] Recorded Stripe test-mode run for charge and capture (needs a test key).

## Implementation notes (draft PR, 19 Dec, Claude Code for Nuno)

- **Implemented before the T003 approval and the T004 test design** (both still open after Afonso's review of 20 Dec). The user accepted this on 19 Dec, following the WW-89/WW-90 precedent. The PR is a draft and **must not merge** until T003, T004 (D16) and T006 are done. Every oracle value comes from the spec examples, not from an independent design.
- **T011:** done as its own commit, for Afonso to review.
- **T020 deviation:**
  - the plan's `trip.deposit_outcome` column became `uq_ledger_deposit_outcome`, a partial unique index on the ledger: release and capture exclude each other in the database (SC-007);
  - the migration is V30, because V28 is WW-90 (#179) and V29 is WW-28 (#180).
- **T024:** two jobs on two threads give one transition and one ticket. The return racing the job is covered by `TripLifecycleIT` (WW-88).
- **T025 (Q-03):** the return ignores the trip's own RECOVERY ticket when deciding whether the vehicle is blocked, then resolves that ticket. The returning user is the actor in its history.
- **T040:**
  - `OvertimeDuplicationIT` uses 2 seeds and 40 trips: 20 late returns and 20 operator closures with capture.
  - Each run delivers 130 to 135 forced faults (F1 to F8) over create, confirm, retrieve and capture, and more than 2000 reconciler retries.
  - Result: 0 duplicate ledger rows, one charge and one capture per trip, and every payment settled.
  - Negative control: when the saved intent is ignored, a trip is charged twice and the test fails.
  - The run found W118-F-09.
- **T035:**
  - the ticket list carries the overdue trip as `tripId` (from `maintenance_ticket.trip_id`), and the screen uses it. Until 20 Dec the screen parsed the trip from the ticket description; the field replaced that, after Francisco's review of #181;
  - the e2e stubs the list and the closure at the network edge, and the real closure is covered by `OverdueRecoveryIT` and Cucumber;
  - `OverdueRecoveryIT.theOperatorListCarriesTheTripOfTheRecoveryTicket` checks the field.
- **T031:** no separate fleet IT. `recoverFromTrip` is covered by `VehicleHubTest` and `OverdueRecoveryIT` (MAINTENANCE, no hub, repeat).
- **Not done:**
  - T043 (Stripe test mode, human);
  - S is evaluated by the minute job only. A return before the job's next run is charged without S.

## Review of 20 Dec (Afonso, #181, changes requested)
- [x] R1 R-4 / Q-05: a user's fault report deduplicated into another reporter's unresolved ticket is kept (`ticket_report`, V30) and found by `firstFaultReportedBy`; `OverdueRecoveryIT.aDeduplicatedReportOfTheTripUserStillReleasesTheDeposit` through the real `/api/v1/fault-reports` (negative control: without the record the deposit is captured and the test fails).
- [x] R2 `OverdueJob` locks the trip and checks it is still `OVERDUE` before opening the recovery ticket, in one transaction; `OverdueTicketRaceIT` returns the vehicle in the middle (negative control: without the lock an unresolved ticket stays and the test fails).
- [x] R3 `OvertimeCharges` does not confirm when `saveRef` lost the lease (0 rows); `OvertimeLeaseIT` (negative control: the old code confirms and the test fails). W118-F-10 corrected. W118-F-09: the ~24 h delay is accepted for the MVP (PO); the idempotency key stays stable; counters `workwheels.billing.overtime.retried` and `.lease_lost` for monitoring. Progressive backoff is a follow-up.
- [x] R4 W118-F-07 (PO): S is also evaluated at the return and at the operator's closure (`OvertimeStops`); `OverdueRecoveryIT.aReturnBeforeTheNextJobRunIsChargedOnlyUpToTheProvenStop` (negative control: without it the return is charged 2 blocks and the test fails).
- [x] R5 W118-F-05 confirmed by the PO: keep the ledger index; the plan is updated.
- Open: T043 Stripe test mode; T003/T004 (human); scale limits documented post-MVP.

