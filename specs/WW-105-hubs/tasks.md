> Status: Draft for review, not approved. Prepared 2026-12-07.

# Tasks: WW-105 — Register hubs and their capacity

**Input**: [spec.md](spec.md), [plan.md](plan.md), [research.md](research.md), [data-model.md](data-model.md), [contracts/](contracts/)

**Tests**: required (constitution §1; QA Manual selective TDD). BR11/BR23 capacity is treated as a critical rule like quotas and overlaps: its tests are written first and must fail for the intended reason (RED) before implementation. The QA Manual names "overlapping reservations, quotas and charge idempotency" explicitly; including capacity is a proposal, pending review.

**Every task from T003 onward, tests included, is blocked until the spec is approved** and until the review question named on the task is answered. Paths are relative to `app/backend/src/main/java/pt/ua/workwheels/` (main), `app/backend/src/test/java/pt/ua/workwheels/` (test) unless stated.

## Format: `[ID] [P?] [Story] Description`

---

## Phase 1: Setup

- [ ] T001 Confirm spec approval and the answers to RQ-01..RQ-06 recorded in `specs/WW-105-hubs/review-questions.md`; QA splits umbrella WW-119 into per-criterion Tests (keys replace "pending" in `specs/WW-105-hubs/traceability.md`)
- [ ] T002 Rebase on main after PR #84 (WW-116) if merged; pick the next free Flyway version at that moment

---

## Phase 2: Foundational (blocking prerequisites, includes day-1 contracts)

- [ ] T003 [P] Publish `organization/api/Hubs.java`, `HubView.java` per `contracts/organization-api-hubs.md` (blocked until spec approved)
- [ ] T004 [P] Publish `organization/api/HubCapacity.java`, `CapacityDecision.java`, `HubOccupancy.java` per `contracts/capacity-check.md` (blocked until spec approved; RQ-01)
- [ ] T005 [P] Publish `fleet/api/VehicleHubs.java`, `VehiclePlacement.java`, `PlacementResult.java` per `contracts/vehicle-current-hub.md` (blocked until spec approved)
- [ ] T006 Write ArchUnit rules in test `ArchitectureTest.java`: organization domain free of Spring/JPA; `organization..` must not depend on `fleet..` (fails today because of `SyntheticDataLoader`: expected RED)
- [ ] T007 Move `SyntheticDataset`/`SyntheticDataLoader` out of `organization` to `seed/` (proposed, pending review) so T006 passes (blocked until spec approved)
- [ ] T008 Write `FlywayUpgradeIT`-style test for the new migration and RLS on `hub` (no scope → no rows; client scope → own rows) in test `organization/HubTenantIsolationIT.java` (RED)
- [ ] T009 Migration `app/backend/src/main/resources/db/migration/V<next>__hubs_and_current_hub.sql`: `hub` + RLS, `vehicle.current_hub_id` + index; composite FK and CHECK only if RQ-04 confirms; margin column only if RQ-07 chooses it (blocked until spec approved; RQ-04, RQ-07)

**Checkpoint**: contracts merged and announced to WW-23, WW-13, WW-29, WW-30, WW-33, WW-88.

---

## Phase 3: User Story 3 — capacity rule (P1, critical rule, TDD)

- [ ] T010 [P] [US3] Unit test `organization/domain/CapacityRuleTest.java`: 60 allocated → 80 ACCEPTED, 79 WARNING, 70 WARNING, 60 WARNING, 59 BELOW_ALLOCATED_FLEET; per hub 5/4 admit, 5/5 HUB_FULL; integer arithmetic (RED)
- [ ] T011 [US3] Implement `organization/domain/CapacityRule.java` (pure) to make T010 pass (blocked until spec approved; RQ-02, RQ-03, RQ-05)
- [ ] T012 [US3] Integration test `organization/HubCapacityIT.java`: capacity decrease refused below fleet (59) and below occupancy; warning at 70; nothing persisted on refusal (RED)
- [ ] T013 [US3] Integration test `organization/HubCapacityConcurrencyIT.java`: two concurrent decreases on two hubs of one organization never break I2; decrease vs placement on one hub never breaks I1 (RED)
- [ ] T014 [US3] Implement `organization/application/HubCapacityService.java` (`MANDATORY`, organization then hub lock) and `fleet/application/FleetHubOccupancy.java` (blocked until spec approved; RQ-01, RQ-05)
- [ ] T015 [US3] Test that `HubCapacity` called without a transaction fails fast, in `organization/HubCapacityIT.java`

---

## Phase 4: User Story 1 — register a hub (P1)

- [ ] T016 [P] [US1] Unit test `organization/domain/HubTest.java`: name, location, capacity ≥ 1 field errors (RED; formats per RQ-06)
- [ ] T017 [P] [US1] Cucumber `app/backend/src/test/resources/features/organization/hub-registration.feature` (`@REQ_WW-105`), AC1 and AC4 scenarios; steps in test `acceptance/HubSteps.java` (RED)
- [ ] T018 [US1] Implement `organization/domain/Hub.java`, `organization/adapter/persistence/JdbcHubRepository.java`, `organization/application/HubService.java` (register, change capacity with optimistic version) (blocked until spec approved; RQ-06)
- [ ] T019 [US1] Implement `organization/adapter/web/HubController.java` per `contracts/hubs-rest-api.md`, route rules in `iam/SecurityConfiguration.java`, Problem codes (blocked until spec approved; RQ-12)

---

## Phase 5: User Story 2 — placement and the per-hub limit (P1)

- [ ] T020 [P] [US2] Unit test `fleet/domain/VehicleTest.java`: `placeAt` refused when already at a hub or in use; `edit`/`allocatedTo` keep `currentHubId` (RED)
- [ ] T021 [US2] Integration test `fleet/VehiclePlacementIT.java`: 6th vehicle on a capacity-5 hub refused, hub stays at 5 (AC2) (RED)
- [ ] T022 [US2] Concurrency test `fleet/VehiclePlacementConcurrencyIT.java`: 2 concurrent placements on the last place × 50 runs, and 20 concurrent on one place; exactly one success per free place; assert I1 on persisted rows (AC6) (RED)
- [ ] T023 [US2] Implement `Vehicle.currentHubId`, `VehicleEntity.currentHubId`, `fleet/application/VehiclePlacementService.java` (vehicle lock then `HubCapacity.admitVehicle`), `PUT /api/v1/vehicles/{id}/current-hub` (blocked until spec approved; RQ-04, RQ-09)
- [ ] T024 [US2] Cucumber scenarios AC2, AC6 in `features/organization/hub-capacity.feature`

---

## Phase 6: User Story 4 — tenant isolation (P1)

- [ ] T025 [P] [US4] Two-organization API test (Cucumber AC5): read, list, place, change capacity on another organization's hub → 404, body equal to unknown id except `instance` (RED)
- [ ] T026 [US4] Negative control: the test in T008 fails when the `hub` policy is removed (document the run in the handoff)

---

## Phase 7: User Story 5 — seed with real hubs (P2)

- [ ] T027 [US5] Update test `organization/SyntheticDatasetTest.java` (moved to `seed/`): 4 hubs with fixed ids; per-organization placed counts and capacities from research.md R6; no hub over capacity; no organization below BR23 or margin; unallocated vehicles without hub and inactive (RED)
- [ ] T028 [US5] Update `SyntheticDataLoaderIT.java`: hubs created, placed vehicles active, idempotent re-run, fail-closed on mismatching hub content
- [ ] T029 [US5] Implement seed change (`SyntheticDataset`, `SyntheticDataLoader`, seed-only system path on `FleetApi`), new manifest (blocked until spec approved; RQ-10, RQ-11)

---

## Phase 8: Operator hub page

- [ ] T030 [P] Playwright journey in `app/e2e/` for hub list, register, capacity change with refusal and warning; axe check (adding `@axe-core/playwright` is a dependency decision for the team) (RED)
- [ ] T031 Implement `app/frontend/src/pages/Hubs.tsx` and route; errors and warnings as text with `role="alert"`/`status` (blocked until spec approved)

---

## Phase 9: Polish and handoff

- [ ] T032 OpenAPI assertions for hub routes and `HUB_*` codes in test `api/OpenApiIT.java`
- [ ] T033 Run `make test`, `make integration`, `make frontend-build`, `make e2e`; fill `qa/handoff-contract.md` sections with real results only
- [ ] T034 Ask the team to record the F12 outcome (ADR 0011 addendum is the team's decision, not this story's)

## Dependencies & order

- T003–T005 first (day 1), independent of the open product questions except RQ-01.
- Phase 3 before Phases 4–5 (they call the check). Phase 6 after 4–5. Phase 7 after RQ-10. Phase 8 after Phase 4.
- [P] tasks touch different files.
