> Status: Draft for review, not approved. Prepared 2026-12-07.

# Tasks: WW-33 — Relocate vehicles between hubs

**Input:** [spec.md](spec.md), [plan.md](plan.md), [data-model.md](data-model.md), [contracts/](contracts/), [test-strategy.md](test-strategy.md).
**All implementation tasks are blocked until the spec is approved** (Q1–Q7 decided) **and WW-105 and WW-116 (PR #84) are merged.** Tests come first for the critical rules (capacity under concurrency, idempotent completion), per the QA Manual's selective TDD.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no dependency).
- **[Story]**: US1 create/assign, US2 stays at origin, US3 atomic completion, US4 active trip.

## Phase 0: Gate (no code)

- [ ] T001 Record PO answers to Q1–Q7 in spec.md Clarifications with their tier; remove the matching `[NEEDS CLARIFICATION]` markers.
- [ ] T002 Confirm WW-105 plan: hub query, capacity operation name and refusal code, F12 lock and lock order (Q9).
- [ ] T003 Re-read PR #84 at its merged commit; update plan.md if ticket fields, `FleetApi`, `TicketService` or V9 changed.
- [ ] T004 Agree Q8 (endpoint shape) with the WW-116 owner; agree Q2 reassignment contract with the WW-30 owner if Q2-A is chosen.

## Phase 1: Foundational (blocked until spec approved)

- [ ] T005 Migration `V<next free at merge>__relocation.sql`: `vehicle_relocation` with checks, FKs, index and RLS (`app/backend/src/main/resources/db/migration/`).
- [ ] T006 [P] Extend `FlywayUpgradeIT` expectations for the new migration (`app/backend/src/test/java/pt/ua/workwheels/FlywayUpgradeIT.java`).
- [ ] T007 [P] Two-tenant RLS IT for `vehicle_relocation` (write first; fails until T005) in `app/backend/src/test/java/pt/ua/workwheels/maintenance/RelocationTenantIsolationIT.java`.
- [ ] T008 Pessimistic vehicle read `findByIdForUpdate` in fleet persistence, unless WW-30 already added it (`fleet/adapter/persistence/VehicleJpaRepository.java`, `PostgresVehicleRepository.java`).

## Phase 2: US1 — Create and assign (P1) (blocked until spec approved)

- [ ] T009 [P] [US1] Unit tests `RelocationTest` (same hub refused, complete once) in `app/backend/src/test/java/pt/ua/workwheels/maintenance/domain/`.
- [ ] T010 [P] [US1] Unit tests `RelocationServiceTest` for create: cross-organization, origin mismatch (Q5), active trip, existing relocation (Q6), with fakes.
- [ ] T011 [US1] `Relocation` domain record and `RelocationRepository` port (`maintenance/domain/`).
- [ ] T012 [US1] `RelocationService.create`: ticket + route in one transaction (`maintenance/application/`).
- [ ] T013 [US1] Persistence adapter (`maintenance/adapter/persistence/`).
- [ ] T014 [US1] `RelocationController` create/read, exception handler with reason codes; security gates in `iam/SecurityConfiguration.java`.
- [ ] T015 [P] [US1] Cucumber `relocation.feature` scenarios for AC1 with `@REQ_WW-33 @TEST_<key>` (`app/backend/src/test/resources/features/maintenance/`) and step definitions.

## Phase 3: US3 + US2 + US4 — Completion (P1) (blocked until spec approved)

- [ ] T016 [P] [US3] Concurrency IT (write first, keep RED evidence): last free place, N completions → exactly one (`maintenance/RelocationConcurrencyIT.java`).
- [ ] T017 [P] [US3] Concurrency IT (write first): same relocation completed N times → one move (AC5).
- [ ] T018 [P] [US4] IT: completion vs trip start (`IN_USE`) on the same vehicle; creation refused for `IN_USE`.
- [ ] T019 [P] [US2] IT: before completion, current hub = origin and counts unchanged (per Q1 decision).
- [ ] T020 [US3] `FleetApi.relocate` per [contracts/fleet-relocation-port.md](contracts/fleet-relocation-port.md), with vehicle lock and WW-105 capacity call (`fleet/api/`, `fleet/application/VehicleService.java`).
- [ ] T021 [US3] `RelocationService.complete`: lock relocation row, idempotent return, call fleet, record completion, ticket status per Q3.
- [ ] T022 [US3] Completion endpoint and role rule (Q3).
- [ ] T023 [P] [US3] Cucumber scenarios for AC2–AC5.
- [ ] T024 [P] Architecture test: maintenance → `fleet.api`/`organization.api` only; fleet does not import maintenance/booking.

## Phase 4: UI (blocked until spec approved)

- [ ] T025 [US1] Relocation fields (origin, destination) on the WW-116 ticket page `app/frontend/src/pages/Tickets.tsx`; unit test for formatting/validation helpers.
- [ ] T026 [US3] "Complete relocation" action and refusal messages.
- [ ] T027 [P] Playwright `app/e2e/tests/relocations.spec.ts`: create, assign, complete, full-hub refusal; axe check.

## Phase 5: Polish

- [ ] T028 Handoff per `qa/handoff-contract.md` with real command results; Xray split of WW-48 by QA (re-scoped per traceability.md).

## Dependencies

- Phase 0 before everything. T005 before T007/T013. T008 and WW-105 before T020. T020 before T021. T016–T019 written before T020–T021 (RED first).
- External: WW-105 (hubs, `currentHub`, capacity), WW-116 (tickets), WW-87 (`IN_USE` transition; tests simulate it until then), WW-35 (only if Q3-A), WW-30 (only if Q2-A).
