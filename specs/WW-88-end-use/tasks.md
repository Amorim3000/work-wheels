> Status: PO-authorized implementation in progress; independent QA approval remains pending. Decisions are recorded in [decisions.md](decisions.md). `[P]` = can run in parallel (different files). RED = failing test first, GREEN = minimal code. Paths use `…/` = `app/backend/src/main/java/pt/ua/workwheels/`, `T/` = `app/backend/src/test/java/pt/ua/workwheels/`.

## Phase 0: preconditions (blocking)

- [x] T001 Confirmed in the shared V23 `trip_and_ledger` migration: `actual_end`, `end_hub_id`, `full_hub_extension_at`, FK and CHECK constraints are present.
- [ ] T002 Agree `parkAtReturn` signature with Francisco (Q88-7); agree hand-off with Nuno (`contracts/ww118-handoff.md`)
- [ ] T003 QA splits WW-95 (traceability); independent test design in `specs/WW-88-end-use/test-design/`

## Phase 1: fleet `parkAtReturn` (US1, US3)

- [ ] T010 RED `T/fleet/application/ParkAtReturnTest` + shared contract test run against fake and real: every outcome, repeat, preconditions (relocation marker, wrong hub, RESERVED), state table, `active` untouched
- [ ] T011 GREEN `…/fleet/api/VehicleHubs.java`, `ReturnResult.java`, `…/fleet/application/VehiclePlacementService.java` (on `assignHub`, no capacity code), history entry (`LifecycleCause.TRIP_ENDED` is added by WW-87, A4)
- [ ] T012 RED+GREEN `VehicleWithdrawn(BLOCKED)` (with `organizationId`) published after commit for `PARKED_IN_MAINTENANCE` (A6)
- [ ] T013 RED integration: two returns to the last place against the real `HubCapacity`; return versus capacity decrease (both orders). Checkpoint: occupancy ≤ capacity after each

## Phase 2: domain rules, pure (US2, US5) `[P]` with Phase 1

- [ ] T020 RED+GREEN `…/booking/domain/ReturnTiming` (warnings, `returnBy`, boundaries, 15-minute rule, extension +15)
- [ ] T021 RED+GREEN `…/booking/domain/NearestHubs` (distance in whole metres, name, id, max 3, same organization, free places, excludes refused hub)
- [ ] T022 RED+GREEN `…/booking/domain/BlockedDecision` (ticket OR any blocking code, unknown blocks, cosmetic never)
- [~] T023 Trip aggregate end/extension guard foundation exists in shared `Trip`; completed repeat and return service remain pending.
- [ ] T024 jqwik properties for T020–T021; PIT baseline on `booking.domain`

## Phase 3: end transaction (US1, US2, US3, US4)

- [ ] T030 RED Cucumber `features/booking/end-trip.feature` (tags `@REQ_WW-88 @ACn`, `@concurrency`): AC1–AC5 with a fake `Settlement`
- [ ] T031 GREEN `…/booking/application/EndTripService` (lock order of `plan.md`, reads after the vehicle lock, value outcome for `HUB_FULL`, conditional updates), `…/booking/adapter/web/TripController` (`POST /trips/{id}/end`), Problem mappings, `SecurityConfiguration` entry (Francisco)
- [ ] T032 RED+GREEN lock-order helper test: no advisory or organization lock, order booking → trip → vehicle → hub → ledger
- [ ] T033 RED+GREEN alternatives read after commit (`AlternativesQuery`)
- [ ] T034 RED+GREEN idempotency: double request, simultaneous requests, other-hub repeat, repeat after `HUB_FULL` (no second extension)
- [ ] T035 RED+GREEN isolation: other organization hub/trip 404 identical; non-BYPASSRLS two-organization test
- [ ] T036 RED+GREEN AC4 and the 422/404 order
- [ ] T037 After commit: reassignment of future bookings (WW-30 `reassignBooking` via the event, no lock held) for a maintenance return, and lost-event sweep case. Checkpoint: AC1 maintenance branch green

## Phase 4: billing hand-off (US3, US6)

- [ ] T040 RED+GREEN call `Settlement.onTripEnded` (text and `requestRelease` in WW-87): `DEPOSIT_RELEASE PENDING` once; `NOTHING_HELD` raises the anomaly metric and does not block; DB-only (no provider call)
- [ ] T041 RED integration with the provider stub: refused, timeout, 5xx, slow (30 s): end returns 200 fast; `PENDING` retried with the same key to one effective release; restart between commit and call
- [ ] T042 RED+GREEN `booking.api.TripLifecycle` (`markOverdue`, `closeAfterRecovery`; outcomes `TRANSITIONED`, `UNCHANGED`, `NOT_ACTIVE`), `TripReads.overdueCandidates` and `historyOf`; twice → one transition; return vs `markOverdue` both orders; OVERDUE return (Q88-3)
- [ ] T043 `[P]` `CompletedTrips.between` (the only completed read) and adapter hand-off to WW-24; boundary cases (`contracts/completed-trip-facts.md`)

## Phase 5: trip read and UI (US5)

- [ ] T050 RED+GREEN `GET /trips/{id}` additions on WW-87's view (`returnBy`, `actualEnd`, `endHubId`, `warnings[]` content) with an injected clock
- [ ] T051 `[P]` Frontend: warning banner, end action, hub selector, full-hub panel, confirmation; Playwright + axe (keyboard, aria-live)

## Phase 6: conditional and cross-cutting

- [ ] T060 (only after PO answers XD-22) RED+GREEN `quota_end` shrink only; predicate shared with WW-30
- [ ] T061 Metrics of `plan.md`; ArchUnit "no capacity decision outside `HubCapacity`"
- [ ] T062 Exploratory charter at the checkpoint (QA Manual §5.6); update OpenAPI text for the new codes; `VEHICLE_BUSY` is 409, `BOOKING_BUSY` 503
- [ ] T063 Run `make test`, `make integration`, `make frontend-build`, `make verify`; write the handoff with real results
- [ ] T064 AI declaration in the PR (`qa/handoff-contract.md` §3, `qa/ai-log-template.md`): tool, model, what it produced
- [ ] T065 Independent AI review of the PR against the approved criteria; each finding gets a human disposition (finding, severity, file/line, evidence, accepted/rejected/false positive, verification) recorded in the PR
- [ ] T066 QA creates the real Xray Tests of the WW-95 split; replace every `@TEST_TBD-new-split-of-WW-95` and `@TEST_WW-95` tag with the real key before the features move under `app/` (`xray-preflight.py` needs real keys); import the execution result of the integrated revision
- [ ] T067 Product Owner and QA acceptance (separate from merge and from CI)

## Dependencies

Phase 0 → everything. Phase 1 and 2 in parallel. Phase 3 needs 1 and 2. Phase 4 needs 3 and WW-87's ledger. Phase 5 needs 2 and 3. Phase 6 last.
