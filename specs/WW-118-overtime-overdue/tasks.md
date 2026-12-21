# Tasks: WW-118 — Overtime charges and overdue trips

**Plan:** [plan.md](plan.md) | Written 2026-12-18 by Claude Code at Nuno's request. `[HUMAN]` tasks are done by a person; nothing below Phase 0 starts before Phase 0 is done.

## Phase 0 — Agreement
- [x] T001 Spec drafted and updated with the PO decisions of 17 Dec and Francisco's review of 18 Dec.
- [x] T002 Plan and tasks drafted against #162 at `f0273984`.
- [ ] T003 [HUMAN, PO] Approve the spec and this plan. Decide whether slices 2 and 3 fit I5 or move to the next iteration.
- [ ] T004 [HUMAN, not the implementer] Independent test design (critical feature, D16): oracle values for US1–US4, reviewed by Afonso as the Jira says.
- [ ] T005 [HUMAN] Split the umbrella Xray Test WW-122 into the per-criterion Tests of the spec and add the keys here.
- [x] T006 [HUMAN, Afonso] Confirm Q-01 (`fullHubExtensionAt`) and Q-07 (`recoverFromTrip`) for WW-88. Confirmed by Afonso in #175 on 19 Dec.
- [x] T007 Wait for #162 (WW-87/88) and #154 (WW-28 GPS) on `main`. Both merged; spec and plan rechecked against `main` at `2691e726` on 19 Dec.

## Phase 1 — Slice 1: overtime at the end of a trip (US1, US2.1)
- [ ] T010 `billing.domain.OvertimePolicy` with every spec example, the exact boundary, a 1 ms delay, D ≤ G and an early return; jqwik property of SC-002; PIT on `billing.domain`.
- [ ] T011 `TripEndFacts`: `fullHubExtensionAt`, `overdueThreshold`, `overtimeStoppedAt` (one small commit touching WW-88's code, for Afonso to review on its own).
- [ ] T012 `Settlement.onTripEnded` records the `OVERTIME` intent (> 0 only, key `trip:<id>:OVERTIME`) in the end transaction; IT with the Stripe stub (accept, refuse, time out); no row for 0 blocks.
- [ ] T013 Reconciler executes `OVERTIME` after commit with the stable key; IT for retry after a provider error.
- [ ] T014 Cucumber scenarios for US1 and US2.1 (`@REQ_WW-118`, one `@TEST_` each).

## Phase 2 — Slice 2: overdue job and recovery ticket (US2.2–US2.5, US4.1–US4.4)
- [ ] T020 Migration: `trip.overtime_stopped_at`, `trip.deposit_outcome`, `maintenance_ticket.trip_id` and the unique partial index; `FlywayUpgradeIT` updated; RLS IT with the application role.
- [ ] T021 `TripReads.overdueCandidates` applies the threshold in SQL before paging. Negative control: the new starvation test (250 not-yet-overdue trips, SC-006) fails on the current `findOverdue` query first.
- [ ] T022 `MaintenanceApi.openRecoveryTicket` (system actor, P1, blocking, 4 h, correlated by trip id) and `firstFaultReportedBy`.
- [ ] T023 `booking.application.OverdueJob` (every minute, injected clock, one candidate per transaction in its organization scope, lock order trip → vehicle → ticket); `Trip.recordOvertimeStop` set once from `LatestTelemetryQuery.stationaryProofAt`.
- [ ] T024 Concurrency IT: the job run twice and on two threads gives one transition and one ticket (SC-005); a return and the job in the same second.
- [ ] T025 A user return from `OVERDUE` closes the recovery ticket and records it in the ticket history (Q-03).
- [ ] T026 Cucumber scenarios for US2 and US4.1–US4.4.

## Phase 3 — Slice 3: closure by the operator (US3, US4.5, US4.6)
- [ ] T030 `TripLifecycle.closeAfterRecovery(tripId, closedAt, faultConfirmed)` sets `actualEnd`. Negative control: the test that asserts `actualEnd` fails on the current `Trip.closeAfterRecovery` first.
- [ ] T031 `fleet.api.VehicleHubs.recoverFromTrip` with the conditions of FR-010; fleet ITs for the refused states, another organization, idempotency and one `TRIP_ENDED` transition.
- [ ] T032 `Settlement.onTripRecovered`: `OVERTIME` at the cap plus exactly one of `DEPOSIT_CAPTURE` / `DEPOSIT_RELEASE`; `deposit_outcome` refuses the other kind (SC-007). Negative control: without the column check the exclusivity test fails.
- [ ] T033 Reconciler executes `DEPOSIT_CAPTURE` after commit; IT with the stub.
- [ ] T034 `POST /api/v1/trips/{id}/recovery`: security rule, 403/404/409, repeat; OpenAPI.
- [ ] T035 Frontend: close an overdue trip from its recovery ticket, with the fault confirmation; vitest and a Playwright e2e with axe.
- [ ] T036 Cucumber scenarios for US3, US4.5 and US4.6.

## Phase 4 — Evidence and hand-off
- [ ] T040 SLO7 run: 100 forced faults and retries over end, closure and provider calls; 0 duplicates; negative control.
- [ ] T041 `make verify` and `make e2e` on a fresh stack; record the results in `handoff.md`.
- [ ] T042 AI log rows (author part only); PR with the AI assistance section.
- [ ] T043 [HUMAN] Recorded Stripe test-mode run for charge and capture (needs a test key).
