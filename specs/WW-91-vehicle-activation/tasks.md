> Status: Draft for review, not approved. Prepared 2026-12-07.

# Tasks: WW-91 — Activate, deactivate and retire vehicles

**Input:** [spec.md](spec.md), [plan.md](plan.md), [data-model.md](data-model.md), [contracts/](contracts/), [test-strategy.md](test-strategy.md).

**How to read the task tags:**
- **Format:** `[ID] [P?] [Story] Description`. `[P]` means the task can run in parallel. US1–US5 are the spec's user stories.
- **Implementation tasks are blocked until the spec is approved.** Tasks marked **⛔ Qn** are also blocked by that open question.
- **Test-first:**
  - The QA Manual requires selective TDD for critical rules (overlap, quota, charges). That applies to the reassignment (C4).
  - For the lifecycle guards, test-first is applied as well: the decision table is a direct oracle from the spec.
  - Keep the RED and GREEN evidence.

## Phase 0 — Agreements (no code)

- [ ] T001 Get answers to Q2, Q3, Q4, Q5, Q6, Q7 from the PO. Record each answer in `spec.md` Clarifications with its tier, and remove the matching markers.
- [ ] T002 Agree Q1 (who builds the reassignment) and C4 with Afonso (WW-30 owner). Agree C3 with the WW-90 owner (Q11).
- [ ] T003 Agree Q13 (signal delivery and recovery) with the WW-30 and WW-28 owners. Confirm Q15 and Q12 with the PO.
- [ ] T004 QA: split umbrella WW-98 into one Test per AC (titles in [traceability.md](traceability.md)) and supply the `@TEST_` keys.

## Phase 1 — Setup (blocked until the spec is approved)

- [ ] T005 Rebase on main after PR #84 (WW-116) merges. Take the next free Flyway version. Reconcile `FleetApi`, `SystemFleetApi`, `VehicleService` and `SecurityConfiguration`.
- [ ] T006 [P] Add a `Clock` bean to the fleet configuration (or reuse `organization/OrganizationConfiguration.clock` through a shared bean), injected into `VehicleService`.

## Phase 2 — Foundational: history on every path (blocked until the spec is approved; ⛔ Q11)

- [ ] T007 [US4] **Test first:** in `app/backend/src/test/java/pt/ua/workwheels/fleet/VehicleLifecycleHistoryIT.java`, check that register, edit (no flag/state change), `markUnderMaintenance` (system) and each new operation write exactly as many history rows as changes, with actor and time. It must fail now.
- [ ] T008 [US4] Migration (next free version): `vehicle_lifecycle_change` table, RLS policy as V7, append-only guard, optional BASELINE backfill (Q11 c). Extend `FlywayUpgradeIT` for the upgrade path.
- [ ] T009 [US4] Add the domain `LifecycleTransition` and the port `VehicleLifecycleChangeRepository`; add the persistence adapter and entity.
- [ ] T010 [US4] In `VehicleService`, add a single private `apply(...)` that every state/flag change goes through, including `markUnderMaintenance` and PR #84's `markUnderMaintenanceUnlessInUse`. T007 turns green.
- [ ] T011 [P] [US4] Implement the C3 `fleet.api.VehicleLifecycleHistory` query, with an IT covering half-open periods and `latestBefore`.
- [ ] T012 [P] [US5] Two-tenant RLS test for the history table (pattern `fleet/TenantIsolationIT`).

## Phase 3 — US1 activate and US3 retire (blocked until the spec is approved)

- [ ] T013 [US1][US3] **Test first:** decision-table unit test `fleet/domain/VehicleLifecycleTest.java` with 5 states × 2 flags × 3 operations, built from [data-model.md](data-model.md). Cells pending Q6/Q7/Q8/Q10 are written as `@Disabled("pending Qn")`, not guessed.
- [ ] T014 [US1][US3] Add `Vehicle.activate/deactivate/retire` and `VehicleLifecycleConflictException(currentState, active)`. T013 turns green.
- [ ] T015 [US1][US3] Add the C1 endpoints in `VehicleController`, the error mapping in `VehicleExceptionHandler` (including `currentState` on `VEHICLE_NOT_EDITABLE`), and the `SecurityConfiguration` matchers.
- [ ] T016 [US1][US3][US5] Add `fleet/VehicleLifecycleApiIT.java`:
  - success paths;
  - 401, 403 for CLIENT_MANAGER, EMPLOYEE, TECHNICIAN and ADMIN;
  - 404 for an unknown or malformed id;
  - 409 with `currentState`;
  - stale version.
- [ ] T017 [US3] Concurrency IT: retire racing a state change to IN_USE (simulated trip start through the repository, as `vehicle-registration.feature` does for RESERVED). Exactly one wins, over repeated runs.
- [ ] T018 [P] [US1][US3][US5] Cucumber `app/backend/src/test/resources/features/fleet/vehicle-lifecycle.feature`, tagged `@REQ_WW-91` with `@TEST_<key>` from T004.

## Phase 4 — US2 deactivate (fleet side blocked until the spec is approved; booking side ⛔ Q1–Q5)

- [ ] T019 [US2] **Test first:** deactivation emits exactly one `VehicleWithdrawn(DEACTIVATED)` after commit, and none on rollback or no-op.
- [ ] T020 [US2] Implement deactivation and the after-commit publication of C2 (⛔ Q13 for the recovery mechanism).
- [ ] T021 Add an ArchUnit rule: `pt.ua.workwheels.fleet..` must not depend on the `booking`, `maintenance`, `billing`, `reporting` or `telemetry` packages.
- [ ] T022 [US2] ⛔ Q1 Booking-side reassignment, by the agreed owner and per the agreed C4. **TDD with RED/GREEN evidence** covers:
  - moved with an equivalent vehicle;
  - none available, with exactly one notice;
  - turnaround boundary 10:00/10:10 on the target;
  - quota unchanged by the swap;
  - concurrent target taken;
  - idempotent repeat.
- [ ] T023 [US2] ⛔ Q1, Q4 End-to-end IT and Cucumber for AC3, both outcomes, including "no notice when moved".
- [ ] T024 [US2] Concurrency IT: deactivation racing a booking creation (needs WW-30). The final state has no un-reassigned booking on an inactive vehicle.

## Phase 5 — UI (⛔ Q12; after PR #79 merges)

- [ ] T025 [P] Add Activate, Deactivate and Retire actions to `app/frontend/src/pages/Vehicles.tsx`, with a confirmation for retire and the conflict message with the current state. Add Vitest tests.
- [ ] T026 Playwright operator journey with an axe scan (no critical or serious findings), added to `app/e2e/tests/vehicles.spec.ts`.

## Phase 6 — Polish and handoff

- [ ] T027 Update the docs at their owner: ADR 0013 implementation status, `vehicle-contract.md` (activation no longer pending), and the `FleetApi` javadoc (Q9). Those edits belong to the implementation PR, not to this spec.
- [ ] T028 Run `make verify`, plus `make e2e` if UI is in scope. Fill the handoff in `qa/handoff-contract.md` format with real results only. Request one independent review; a human merges.

**Dependencies:**
- T001–T004 come before everything.
- T005 comes before T008.
- T007 → T008 → T009 → T010 → (T011, T012).
- T013 → T014 → T015 → (T016, T017, T018).
- T010 comes before T019 → T020.
- T022 needs WW-30 merged and Q1.
- T023 and T024 need T020 and T022.
- T025 and T026 need PR #79 and Q12.
