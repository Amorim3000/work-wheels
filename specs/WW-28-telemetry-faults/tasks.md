# Tasks: WW-28 — React to telemetry faults

**Input:** [spec](spec.md), [plan](plan.md). A task is ticked only with real evidence.

## Phase 0 — Agreement
- [x] T001 Decisions E2 and W28-D2 recorded (owner, 2026-12-11).
- [x] T002 [HUMAN] Split umbrella Xray Test WW-43 into one Test per criterion (AT-US08-AC1 to AC7, drafted in the owner's import files). Done by the owner on 2026-12-13: AC1 = WW-43, AC2 to AC7 = WW-167 to WW-172.
- [x] T003 [HUMAN, PO] Confirm W28-D1 (priority by category) and decide W28-D3 (AC6 thresholds). Both decided by the PO on 20 Dec in #180 (W28-D3: the proposal, as configurable defaults; W28-D1: confirmed in the approving review).
- [ ] T004 Reviewer approves spec and plan.

## Phase 1 — First slice (AC2 without the booking move, AC3, AC4, AC5, AC7)
- [x] T005 Outbox migration, ports and adapter; `TelemetryService` records faults.
- [x] T006 `TelemetryFaultTickets` and its background runner.
- [x] T007 Unit and integration tests, negative control.
- [x] T008 Cucumber scenarios with `@TEST_` keys (after T002): `features/telemetry/telemetry-faults.feature`, 11 scenarios for AC2 (WW-167), AC3 (WW-168), AC4 (WW-169), AC5 (WW-170) and AC7 (WW-172), without bookings. AC1 (WW-43) and AC6 (WW-171) have no scenario yet.

## Phase 1b — GPS position (R-4)
- [x] T012 Optional `position` in the contract, parser, `VehicleObservation`; simulator sends it (`GPS=0` turns it off).
- [x] T013 V27 migration (renumbered after WW-87/88 merged with V24–V26), conditional upsert keeps `position_since`; `LatestTelemetry.stationaryFor`.
- [x] T015 Review of #154: a gap longer than the BR5 limit restarts `position_since` (W28-D5); `LatestTelemetry.stationaryProofAt` for WW-118; tests for the gap, the exact limit, loss and reacquisition of the fix and the current jitter rule (W28-D4).
- [x] T014 Unit, parser, simulator and PostgreSQL integration tests; Cucumber scenario with its `@TEST_` key.

## Phase 2 — Bookings and alerts
- [x] T009 AC1: organization minimum battery (needs WW-23) and not offered in search (needs WW-30). Rule already in `Availability`; end-to-end tests `TelemetryBookingIT.ac1…` and feature `@TEST_WW-43` (2026-12-18).
- [x] T010 AC2/AC3 booking move to an equivalent vehicle, exactly once (needs WW-30). Code from WW-32 (#167, shared path); tests `TelemetryBookingIT.ac2…`/`ac3…` and a feature `@AC2` scenario (2026-12-18).
- [x] T011 AC6 alerts. Done 19 Dec (draft PR) with the owner's W28-D3 proposal as configurable defaults, which the PO approved on 20 Dec. Movement without a trip uses the fleet state `IN_USE` (WW-87), not WW-31.
