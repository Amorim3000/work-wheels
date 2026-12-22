> Status: **Draft / Pending independent approval.** Approver: none. `[x]` means implemented and its tests passed locally on 2026-12-18; it is not acceptance. Unticked tasks are open, with the reason where it matters. `[BLOCKED:WW-87]` marks were lifted by the temporary integration base.

# Tasks: WW-31 Modify or cancel a booking

## Phase 0: gates (no code)
- [ ] T001 Answer outstanding Q9–Q13, Q15(b), Q21; Q15(a) and Q19 recorded with Afonso, Francisco; record SHAs of WW-30, WW-105, WW-23, WW-22, WW-86 heads used — open: proposals recorded, owners have not answered
- [x] T002 [P] Oracles by the independent designer in `test-design/` and QA approval of C1–C8 (QA Manual §2.3) — done: Nuno (QA) approved C1–C8 in his PR #192 review on 21 Dec 2026 ([review 6442147003](https://github.com/Amorim3000/work-wheels/pull/192#pullrequestreview-6442147003)). That was after the implementation, so it is not a pre-implementation gate

## Phase 1: foundation (after WW-30 core)
- [x] T010 Confirm WW-30's booking columns match data-model.md (no migration here) — done: WW-30 columns reused; no migration added
- [x] T011 `AccountGuard.requireActiveShared` available (A5) or fake in tests — done: `AccountGuard` from the composed base, used by `ChangeBooking`
- [x] T012 `Availability`/quota SQL accept `excludeBookingId`, mode `LIVE` (WW-30 task); `RefusalClassifier` and `BookingDeadlines` available — done: `excludedBookingId` added to `AvailabilityService` and `BookingStore`

## Phase 2: US1 Cancel (P1), checkpoint: AC1 and AC5 pass on PostgreSQL
- [ ] T020 RED `T/domain/BookingCancelTest` (CONFIRMED→CANCELLED; replay; STARTED/RELEASED refused) — partly: cancel transition is covered by WW-30 `BookingTest`, replay and refusals by HTTP tests; no separate `BookingCancelTest`
- [x] T021 GREEN `Booking.cancel(now, CancelReason)` is WW-30's: only the tests are added here — done: `Booking.cancel` reused
- [x] T022 RED `F/booking-cancel.feature` AC1, AC5 `@REQ_WW-31` — done: one feature, `features/booking/booking-change-cancel.feature`; Xray keys missing (T075)
- [x] T023 GREEN `BookingCancellation.cancelOne` next to WW-30's `cancelAllOf` (plan §3.2), `B/adapter/persistence` lock-and-own query — done: `BookingCancellation.cancelOne`
- [x] T024 GREEN `B/adapter/web/BookingChangeController` cancel route, Problem codes — done: in `BookingController`
- [x] T025 RED/GREEN `T/CancelConcurrencyIT` C1, C2, C8 (double cancel, deadlock hunt) — done: `ChangeCancelConcurrencyIT` C1, C2, C8 and the batch pair
- [x] T026 RED/GREEN cancel with withdrawn vehicle (FR-016) `T/CancelVehicleStateIT` — done: `cancelNeverFailsBecauseOfTheVehicle`
- [x] T027 Approved Q1: open-window cancel test and `releaseReservation` call — done: `cancellingAnOpenWindowReleasesItsOwnReservation`

## Phase 3: US2 Change (P1), checkpoint: AC2 incl. original unchanged
- [ ] T030 RED `T/domain/BookingRescheduleTest` incl. jqwik property (no overlap, quota) — partly: `BookingChangeDomainTest`; no jqwik property for reschedule
- [x] T031 GREEN `Booking.reschedule`, shared `validateInterval(excludingSelf)` — done: `Booking.reschedule`; the checks live in `ChangeBooking`
- [x] T032 RED `F/booking-change.feature` AC2a, AC2b (PICT outline) — done: Cucumber `@AC2`; the PICT outline was not executed
- [x] T033 GREEN `B/application/ChangeBooking` (plan §3.3) — done: `ChangeBooking`
- [x] T034 GREEN PATCH route, version handling, `VEHICLE_CHANGED` warning, `RefusalClassifier` mapping (`OVERLAP`/`VEHICLE_UNAVAILABLE`), 503 `BOOKING_BUSY` — done: PATCH route; warning is a string
- [x] T035 RED/GREEN `T/ChangeConcurrencyIT` C5, C6, C7, C9, C12 — done: C5, C6, C7, C9, C12
- [x] T036 RED/GREEN self-exclusion, buffer boundary 10:09/10:10, 120/121, horizon, stored department (BR19), Q6 contained-interval exemption — done: `ChangeAndCancelBookingIT`

## Phase 4: US3 Protection (P1)
- [x] T040 RED/GREEN AC3 `BOOKING_IN_PROGRESS` + `tripId` (`productTripStatusOfBooking` stubbed until WW-87) `[BLOCKED:WW-87 for real trip]` — done: `aTripInProgressIsNeitherCancelledNorChanged`, real trip from the composed base
- [x] T041 RED/GREEN AC4: same organization, other organization, wrong role, two-organization identical 404 — done: `anotherPersonsBookingLooksLikeAnUnknownId`, `onlyEmployeesReachTheRoutes`
- [ ] T042 OpenAPI/Problem schema test for both routes — open: statuses and codes are asserted over HTTP, no OpenAPI schema test

## Phase 5: US4 Port (P2)
- [x] T050 RED `T/PersonBookingsAdapterIT` against WW-30's adapter (count, repeat 0, open window, skip STARTED, MANDATORY, rollback); shared `PersonBookingsPortContractTest` — done: port tests in `ChangeAndCancelBookingIT`; no shared `PersonBookingsPortContractTest`
- [x] T051 (no adapter here) verify `cancelAllOf` lock set (I2) with the real adapter; any gap goes to WW-30 — done: two lock/release defects found and fixed (`BatchCancellationIT`)
- [x] T052 C10 batch concurrency; `OptionalPortWiringIT` green with the real bean — done: batch against create, 100 rounds

## Phase 6: US5 Interplay (P2)
- [x] T060 C4 cancel vs no-show, C3 cancel vs start `[BLOCKED:WW-87]` — done: C11 (cancel against start), C13 (cancel against no-show)
- [x] T061 STARTING-attempt branch + `requestRelease` + C14 with the Stripe stub `[BLOCKED:WW-87]` — done: STARTING attempt and Stripe stub tests; C14 deactivation race
- [ ] T062 C11 vs reassignment, C13 vs ticket/relocation — open: no dedicated race against reassignment, ticket or relocation

## Phase 7: polish
- [x] T070 [P] Meters (plan §6), no id tags — done: `workwheels.booking.cancel`, `workwheels.booking.cancel.batch`, `workwheels.booking.change`; no id tags
- [ ] T071 [P] Update register text (XD-17 modify organization lock; cancel has no account lock, Q15) via PR to the decisions owner
- [ ] T072 PIT on `booking.domain` (goal at least 80%, every survivor classified); `make verify` — open: PIT not run
- [ ] T073 AI declaration (tool, model, what it produced) in the PR; handoff-contract §3
- [ ] T074 Independent AI review of the PR against the approved criteria; human disposition of each finding (finding, severity, file/line, evidence, accepted/rejected/false positive, verification) recorded in the PR Findings and their verification: `doc/content/qa/ai-log.md` §24 (WW-294); human disposition per row pending.
- [ ] T075 Xray: QA creates the 13 in-scope Tests of the WW-46 split (exclude historical split 7); replace every `TBD-new-split-of-WW-46-n` tag by the real key, then import the execution on the integrated revision (`xray-preflight.py` needs real keys before merge to main) Mapping done in WW-294 (21 Dec): 6 scenarios tagged WW-281/283/285/286/287/291; import and readback pending a main run.
- [ ] T076 PO and QA acceptance; a merge alone does not close the story
