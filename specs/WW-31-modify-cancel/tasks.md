> Status: **Draft / Pending independent approval.** Approver: none. No task is done. Paths are planned (`B` = `app/backend/src/main/java/pt/ua/workwheels/booking`, `T` = `app/backend/src/test/java/pt/ua/workwheels/booking`, `F` = `app/backend/src/test/resources/features/booking`). `[P]` = parallelisable. `[BLOCKED:WW-87]` waits for the trip table and billing.

# Tasks: WW-31 Modify or cancel a booking

## Phase 0: gates (no code)
- [ ] T001 Answer outstanding Q9–Q13, Q15(b), Q21; Q15(a) and Q19 recorded with Afonso, Francisco; record SHAs of WW-30, WW-105, WW-23, WW-22, WW-86 heads used
- [ ] T002 [P] Oracles by the independent designer in `test-design/` and QA approval of C1–C8 (QA Manual §2.3)

## Phase 1: foundation (after WW-30 core)
- [ ] T010 Confirm WW-30's booking columns match data-model.md (no migration here)
- [ ] T011 `AccountGuard.requireActiveShared` available (A5) or fake in tests
- [ ] T012 `Availability`/quota SQL accept `excludeBookingId`, mode `LIVE` (WW-30 task); `RefusalClassifier` and `BookingDeadlines` available

## Phase 2: US1 Cancel (P1), checkpoint: AC1 and AC5 pass on PostgreSQL
- [ ] T020 RED `T/domain/BookingCancelTest` (CONFIRMED→CANCELLED; replay; STARTED/RELEASED refused)
- [ ] T021 GREEN `Booking.cancel(now, CancelReason)` is WW-30's: only the tests are added here
- [ ] T022 RED `F/booking-cancel.feature` AC1, AC5 `@REQ_WW-31`
- [ ] T023 GREEN `BookingCancellation.cancelOne` next to WW-30's `cancelAllOf` (plan §3.2), `B/adapter/persistence` lock-and-own query
- [ ] T024 GREEN `B/adapter/web/BookingChangeController` cancel route, Problem codes
- [ ] T025 RED/GREEN `T/CancelConcurrencyIT` C1, C2, C8 (double cancel, deadlock hunt)
- [ ] T026 RED/GREEN cancel with withdrawn vehicle (FR-016) `T/CancelVehicleStateIT`
- [ ] T027 Approved Q1: open-window cancel test and `releaseReservation` call

## Phase 3: US2 Change (P1), checkpoint: AC2 incl. original unchanged
- [ ] T030 RED `T/domain/BookingRescheduleTest` incl. jqwik property (no overlap, quota)
- [ ] T031 GREEN `Booking.reschedule`, shared `validateInterval(excludingSelf)`
- [ ] T032 RED `F/booking-change.feature` AC2a, AC2b (PICT outline)
- [ ] T033 GREEN `B/application/ChangeBooking` (plan §3.3)
- [ ] T034 GREEN PATCH route, version handling, `VEHICLE_CHANGED` warning, `RefusalClassifier` mapping (`OVERLAP`/`VEHICLE_UNAVAILABLE`), 503 `BOOKING_BUSY`
- [ ] T035 RED/GREEN `T/ChangeConcurrencyIT` C5, C6, C7, C9, C12
- [ ] T036 RED/GREEN self-exclusion, buffer boundary 10:09/10:10, 120/121, horizon, stored department (BR19), Q6 contained-interval exemption

## Phase 4: US3 Protection (P1)
- [ ] T040 RED/GREEN AC3 `BOOKING_IN_PROGRESS` + `tripId` (`productTripStatusOfBooking` stubbed until WW-87) `[BLOCKED:WW-87 for real trip]`
- [ ] T041 RED/GREEN AC4: same organization, other organization, wrong role, two-organization identical 404
- [ ] T042 OpenAPI/Problem schema test for both routes

## Phase 5: US4 Port (P2)
- [ ] T050 RED `T/PersonBookingsAdapterIT` against WW-30's adapter (count, repeat 0, open window, skip STARTED, MANDATORY, rollback); shared `PersonBookingsPortContractTest`
- [ ] T051 (no adapter here) verify `cancelAllOf` lock set (I2) with the real adapter; any gap goes to WW-30
- [ ] T052 C10 batch concurrency; `OptionalPortWiringIT` green with the real bean

## Phase 6: US5 Interplay (P2)
- [ ] T060 C4 cancel vs no-show, C3 cancel vs start `[BLOCKED:WW-87]`
- [ ] T061 STARTING-attempt branch + `requestRelease` + C14 with the Stripe stub `[BLOCKED:WW-87]`
- [ ] T062 C11 vs reassignment, C13 vs ticket/relocation

## Phase 7: polish
- [ ] T070 [P] Meters (plan §6), no id tags
- [ ] T071 [P] Update register text (XD-17 modify organization lock; cancel has no account lock, Q15) via PR to the decisions owner
- [ ] T072 PIT on `booking.domain` (goal at least 80%, every survivor classified); `make verify`
- [ ] T073 AI declaration (tool, model, what it produced) in the PR; handoff-contract §3
- [ ] T074 Independent AI review of the PR against the approved criteria; human disposition of each finding (finding, severity, file/line, evidence, accepted/rejected/false positive, verification) recorded in the PR
- [ ] T075 Xray: QA creates the 13 in-scope Tests of the WW-46 split (exclude historical split 7); replace every `TBD-new-split-of-WW-46-n` tag by the real key, then import the execution on the integrated revision (`xray-preflight.py` needs real keys before merge to main)
- [ ] T076 PO and QA acceptance; a merge alone does not close the story
