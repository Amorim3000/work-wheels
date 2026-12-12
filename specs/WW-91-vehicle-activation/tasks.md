> Status: Draft — review consolidated 2026-12-07; not approved.

# Tasks: WW-91 — Activate, deactivate and retire vehicles

**Input:** [spec.md](spec.md), [plan.md](plan.md), [data-model.md](data-model.md), [contracts/](contracts/), [test-strategy.md](test-strategy.md).

**How to read the task tags:**
- **Format:** `[ID] [P?] [Story] Description`. `[P]` means the task can run in parallel. US1–US5 are the spec's user stories.
- **Implementation tasks are blocked until the spec is approved.** Tasks marked **⛔ <item>** are also blocked by that contract or PO approval.
- **Test-first:**
  - The QA Manual requires selective TDD for critical rules (overlap, quota, charges). That applies to the reassignment (C4).
  - For the lifecycle guards, test-first is applied as well: the decision table is an independent oracle from the spec.
  - Keep the RED and GREEN evidence. Nothing here has run.

## Phase 0 — Agreements (no code)

- [ ] T001 Present to the PO, with examples: P3/A (no-equivalent policy, also on retirement, XD-11), P4/A (preserved type eligibility as a BR4 clarification, XD-09), and Q16 (removal refused with unresolved tickets). XD-12 was decided on 2026-12-09 (PR #107). Ask the PO to update WW-91 Jira so D-12 and D-17 are no longer listed as open. Record answers in `review-questions.md`.
- [ ] T002 Agree C4 with Afonso as WW-30 developer: who writes the booking code, warning derivation at read time (nothing stored), "handled" marker, recovery sweep vs outbox, BR20 tie-break. Validate C4 against the WW-30 code that exists at that time (none on origin on 2026-12-07).
- [ ] T003 Agree with WW-87 the open-window swap transitions and the trip-start reuse of C4 (FR-C3, FR-C4). Agree C3 with the WW-90 owner, and with WW-13 that WW-91 adds the ALLOCATED history write to WW-13's allocation operation (Q11 d). Agree seed history with WW-105 (Q11 f).
- [ ] T004 QA: split umbrella WW-98 into one Test per criterion, including AC5 and AC6 (titles in [traceability.md](traceability.md)), and supply the `@TEST_` keys.

## Phase 1 — Setup (blocked until the spec is approved)

- [ ] T005 Rebase on main after PR #84 (WW-116) merges. Take the next free Flyway number. Reconcile `FleetApi`, `SystemFleetApi`, `VehicleService` and `SecurityConfiguration`.
- [ ] T006 [P] Add a `Clock` bean to the fleet configuration (or reuse `organization/OrganizationConfiguration.clock` through a shared bean), injected into `VehicleService`.

## Phase 2 — Foundational: history on every path (blocked until the spec is approved)

- [ ] T007 [US4] **Test first:** in `app/backend/src/test/java/pt/ua/workwheels/fleet/VehicleLifecycleHistoryIT.java`, check that register writes one REGISTER entry, edit (no flag/state change) writes none, `markUnderMaintenance` (system) and each new operation write exactly one entry with actor, time and vehicle version, and a no-op repeat writes none. It must fail first.
- [ ] T008 [US4] Migration "vehicle lifecycle history table with RLS and BASELINE backfill" (next free number at rebase): table, UNIQUE (`vehicle_id`, `vehicle_version`), RLS as V7, append-only guard, BASELINE backfill. Extend `FlywayUpgradeIT` for the upgrade path.
- [ ] T009 [US4] Add the domain `LifecycleTransition` and the port `VehicleLifecycleChangeRepository`; add the persistence adapter and entity.
- [ ] T010 [US4] In `VehicleService`, add a single private `apply(...)` that every state/flag change goes through, including `markUnderMaintenance` and PR #84's `markUnderMaintenanceUnlessInUse`. T007 turns green.
- [ ] T011 [P] [US4] Implement the C3 `fleet.api.VehicleLifecycleHistory` query, with an IT covering half-open periods, ordering by version, and `latestBefore` returning REGISTER/BASELINE when no transition precedes the period.
- [ ] T012 [P] [US5] Two-tenant RLS test for the history table (pattern `fleet/TenantIsolationIT`).
- [ ] T003a [US4] (merge after WW-13) **Test first:** allocating a vehicle writes one ALLOCATED history entry with the organization at the time of the change, in the same transaction. Then add that write to WW-13's allocation operation. WW-91 owns the history table, so WW-91 writes this; WW-13 is not changed otherwise (Developer contract with WW-13).

## Phase 3 — US1 activate and US3 retire (blocked until the spec is approved)

- [ ] T013 [US1][US3] **Test first:** decision-table unit test `fleet/domain/VehicleLifecycleTest.java` with 5 states × 2 flags × 3 operations, built from the matrix in [data-model.md](data-model.md) (not from the code).
- [ ] T014 [US1][US3] Add `Vehicle.activate/deactivate/retire` (retire sets RETIRED and active=false; nothing else) and `Vehicle.confirmRemoval` (Retired only; clears organization and hub, FR-006a) and `VehicleLifecycleConflictException(currentState, active)`. T013 turns green.
- [ ] T015 [US1][US3] Add the C1 endpoints in `VehicleController`, the error mapping in `VehicleExceptionHandler` (including `currentState` on `VEHICLE_NOT_EDITABLE`), and the `SecurityConfiguration` matchers.
- [ ] T016 [US1][US3][US5] Add `fleet/VehicleLifecycleApiIT.java`:
  - success paths and idempotent repeats (200, no history);
  - 401; 403 for CLIENT_MANAGER, EMPLOYEE, TECHNICIAN and ADMIN;
  - 404 for an unknown or malformed id;
  - 409 with `currentState` for Retired, retire Reserved/In use, deactivate In use;
  - stale version.
- [ ] T017 [US3] Concurrency IT: retire and deactivate each racing a state change to IN_USE (simulated trip start through the repository, as `vehicle-registration.feature` does for RESERVED). Exactly one wins, over repeated runs.
- [ ] T018 [P] [US1][US3][US5] Cucumber `app/backend/src/test/resources/features/fleet/vehicle-lifecycle.feature`, tagged `@REQ_WW-91` with `@TEST_<key>` from T004.
- [ ] T019 [US3] Test that retirement leaves `organization_id` and (once WW-105 lands) `current_hub` unchanged, so hub occupancy and `F` do not drop (FR-020, XD-02, XD-12).
- [ ] T019a [US3] **Test first:** `VehicleRemovalIT` for FR-006a: the 10-of-10 hub example (9 of 10 after, `F` −1, one DEALLOCATED entry, global retired total unchanged); not Retired → 409 with `currentState`; repeat → 200 and no entry; unresolved ticket → 409 `VEHICLE_HAS_UNRESOLVED_TICKETS` (needs the `fleet.api.VehicleTicketGuard` port shared with WW-13, implemented by `maintenance`; Developer contract with WW-116; add the ArchUnit rule "fleet never depends on maintenance or booking"); concurrent confirmation and ticket opening on the same vehicle: exactly one order wins and the result is consistent. Then add the endpoint, error mapping and route matcher.
- [ ] T019b [US4] With the WW-35 developer, change `releaseFromMaintenance` to `releaseFromMaintenance(vehicleId, cause)` and write the MAINTENANCE_RELEASED history row in the release transaction (FR-010).

## Phase 4 — US2 deactivate and withdrawal (fleet side blocked until the spec is approved; booking side ⛔ C4)

- [ ] T020 [US2] **Test first:** deactivation and retirement each publish exactly one `VehicleWithdrawn` with the vehicle version after commit, and none on rollback, no-op or refusal.
- [ ] T021 [US2] Implement deactivation and the after-commit publication of C2. The fleet transaction locks only the vehicle.
- [ ] T022 Add an ArchUnit rule: `pt.ua.workwheels.fleet..` must not depend on the `booking`, `maintenance`, `billing`, `reporting` or `telemetry` packages.
- [ ] T023 [US2] ⛔ C4 Booking-side reassignment, by the agreed author and per the agreed C4. **TDD with RED/GREEN evidence** covers:
  - moved to an equivalent vehicle, booking id/department/interval/quota unchanged, no warning;
  - no candidate → booking kept with one warning (⛔ P3/A PO approval for acceptance);
  - candidate only if currently at the hub (P5/A); eligibility from the snapshot (P4/A);
  - turnaround boundary 10:00/10:10 on the target;
  - quota lowered after booking: booking still moved;
  - open-window booking: old vehicle Reserved → Available, new vehicle Available → Reserved, both in history;
  - concurrent target taken; cancellation, trip start or reactivation meanwhile → skipped;
  - technical failure → booking unhandled, no warning; recovery sweep processes it once;
  - idempotent repeat and stale event.
- [ ] T024 [US2] ⛔ C4 End-to-end IT and Cucumber for AC3, both outcomes, including "no notice when moved", for deactivation and retirement.
- [ ] T025 [US2] ⛔ C4 Concurrency IT: deactivation racing a booking creation. The final state has no Confirmed, not-started booking on an inactive vehicle left unprocessed.

## Phase 5 — UI (after PR #79 merges)

- [ ] T026 [P] Extend `app/frontend/src/pages/Vehicles.tsx`: "Activation status" column (replacing "Offered to clients"), separate from the state column; actions allowed by state; confirmation for retire; conflict message with the current state. Add Vitest tests.
- [ ] T027 Playwright operator journey with an axe scan (no critical or serious findings), added to `app/e2e/tests/vehicles.spec.ts`.

## Phase 6 — Polish and handoff

- [ ] T028 Update the docs at their owner: ADR 0013 implementation status, `vehicle-contract.md` (activation no longer pending), and the `FleetApi` javadoc (Q9: telemetry no-op on Retired). Those edits belong to the implementation PR, not to this spec.
- [ ] T029 Run `make verify`, plus `make e2e` for the UI. Fill the handoff in `qa/handoff-contract.md` format with real results only. Request one independent review; a human merges.

**Dependencies:**
- T001–T004 come before implementation; T002 before T023–T025.
- T005 comes before T008.
- T007 → T008 → T009 → T010 → (T011, T012).
- T013 → T014 → T015 → (T016, T017, T018, T019).
- T010 comes before T020 → T021.
- T023 needs WW-30 code and the agreed C4.
- T024 and T025 need T021 and T023.
- T026 and T027 need PR #79.

## Implementation status (2026-12-12)

The specification is still **not approved** (§2.3). The implementation went ahead with the implementer's authorization; see [handoff.md](handoff.md).

- **Done:** T006 to T016 (history tests are in `VehicleLifecycleApiIT`, and the RLS check is there and in `VehicleRemovalIT`), T017 (as fixed interleavings in `VehicleRemovalIT`), T018 (`@TEST_pending`), T019, T019a, T019b, T020, T021, T022 (the rule covers `maintenance` and `booking` only), T026, T028.
- **Partial:** T027 (journey added, no axe scan: the project has no axe dependency), T029 (handoff and checks done; review and merge are human).
- **Pending:** T001 to T004 (PO and team agreements, QA Test keys), T003a (needs WW-13), T005 (not rebased on main: built on the integration base #121), T023 to T025 (need WW-30 and C4).
- **TDD:** the decision table was written before the domain code, from the data model, but no RED run of it was recorded. The integration tests were written after the code.
