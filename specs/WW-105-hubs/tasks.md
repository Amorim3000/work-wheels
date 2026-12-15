> Status: Draft — review consolidated 2026-12-07; not approved. Implementation started 2026-12-11 on the implementer's authorization while the independent approval (QA Manual §2.3) is still pending: a recorded process deviation, see [handoff.md](handoff.md).

# Tasks: WW-105 — Register hubs and their capacity

**Input**: [spec.md](spec.md), [plan.md](plan.md), [research.md](research.md), [data-model.md](data-model.md), [contracts/](contracts/)

**Tests**: written and run on 2026-12-11 (results in [handoff.md](handoff.md)). Originally planned as: Selective TDD (QA Manual): BR11/BR23 capacity is treated as a critical concurrency rule like quotas and overlaps, so its tests are written first and must fail for the intended reason (RED). Including capacity in the TDD list is an Engineering recommendation (the QA Manual names overlaps, quotas and charge idempotency).

**Every task from T003 onward was blocked until the spec is approved.** On 2026-12-11 the person responsible for the implementation authorized the work to go ahead before that approval; the authorization is not an independent approval and does not waive the QA Manual. Checked boxes mean done on the branch, not approved. Paths relative to `app/backend/src/main/java/pt/ua/workwheels/` (main) and `app/backend/src/test/java/pt/ua/workwheels/` (test) unless stated.

## Format: `[ID] [P?] [Story] Description`

---

## Phase 1: Setup

- [ ] T001 Confirm spec approval; QA splits umbrella WW-119 into one Test per criterion (keys replace "pending" in `traceability.md`)
- [x] T002 Rebase on main (after PR #84 if merged); take the next free Flyway version at that moment (origin/main merged; V9 was the next free version)
- [ ] T003 Confirm with WW-23 that `hub.rule_capacity` is added by WW-105

---

## Phase 2: Foundational (day-1 contracts)

- [x] T004 [P] Publish `organization/api/Hubs.java`, `HubView.java` per `contracts/organization-api-hubs.md`
- [x] T005 [P] Publish `organization/api/HubCapacity.java`, `CapacityDecision.java`, `HubOccupancy.java` per `contracts/capacity-check.md` (`sumEffectiveCapacity` is `long`, see handoff)
- [x] T006 [P] Publish `fleet/api/VehicleHubs.java` (`placeFromOperatorLocation`), `VehiclePlacement.java`, `PlacementResult.java` per `contracts/vehicle-current-hub.md`
- [x] T007 ArchUnit rules in test `ArchitectureTest.java`: organization domain free of Spring/JPA; `organization..` must not depend on `fleet..` (RED today because of `SyntheticDataLoader`)
- [x] T008 Move `SyntheticDataset`/`SyntheticDataLoader` to an application-level composition package so T007 passes (XD-16)
- [x] T009 Migration test and RLS test on `hub` (no scope → no rows; client scope → own rows; operator → all) in test `organization/HubTenantIsolationIT.java` (RED) (cases live in `hub/HubCapacityIT.java`)
- [x] T010 Migration "hubs and vehicle current hub" (next free version): `hub` with coordinates, `rule_capacity` with `CHECK (rule_capacity IS NULL OR rule_capacity <= physical_capacity)`, RLS; `vehicle.current_hub_id`, index, composite FK, CHECK; `organization.hub_margin` (`V12__hubs_and_vehicle_current_hub.sql`; V9-V11 are taken by the open PRs #84, #106 and #119)

**Checkpoint**: contracts merged and announced to WW-13, WW-23, WW-29, WW-30, WW-33, WW-87, WW-88.

---

## Phase 3: User Story 3 — capacity rule (P1, TDD)

- [x] T011 [P] [US3] Unit test `organization/domain/CapacityRuleTest.java`: F = 60 → C 80 ACCEPTED, 79/70/60 WARNING, 59 BELOW_ALLOCATED_FLEET; per hub 5/4 admit, 5/5 HUB_FULL; integer arithmetic; physical below explicit rule → BELOW_RULE_CAPACITY (RED)
- [x] T012 [US3] Implement `organization/domain/CapacityRule.java` (pure)
- [x] T013 [US3] Integration test `organization/HubCapacityIT.java`: decrease refused below fleet (59) and below occupancy; refused below explicit rule; raising physical keeps the rule; warning at 70; registration that leaves C < F refused (literal BR23); `F` counts vehicles in every state incl. RETIRED and inactive; nothing persisted on refusal (RED) (`hub/HubCapacityIT.java`)
- [x] T014 [US3] Concurrency test `organization/HubCapacityConcurrencyIT.java`: two decreases on two hubs of one organization never break I2; decrease vs placement on one hub never breaks I1 (RED) (`hub/HubConcurrencyIT.java`, cases C-1…C-10)
- [x] T015 [US3] Implement `organization/application/HubCapacityService.java` (`MANDATORY`, organization then hub lock) and `fleet/application/FleetHubOccupancy.java`
- [x] T016 [US3] Test that `HubCapacity` called without a transaction fails fast

---

## Phase 4: User Story 1 — register a hub (P1)

- [x] T017 [P] [US1] Unit test `organization/domain/HubTest.java`: name, location, latitude, longitude, capacity ≥ 1 field errors (RED)
- [x] T018 [P] [US1] Cucumber `features/organization/hub-registration.feature` (`@REQ_WW-105`), AC1 and AC4; steps in `acceptance/HubSteps.java` (RED) (one file `features/organization/hubs.feature`, the test-design feature unchanged)
- [x] T019 [US1] Implement `Hub`, `JdbcHubRepository`, `HubService` (register, change physical capacity with optimistic version)
- [x] T020 [US1] Implement `HubController` per `contracts/hubs-rest-api.md`, route rules per the authorization matrix in `iam/SecurityConfiguration.java`, Problem codes per XD-14

---

## Phase 5: User Story 2 — initial placement and the per-hub limit (P1)

- [x] T021 [P] [US2] Unit test `fleet/domain/VehicleTest.java`: `assignHub` refused when already at a hub or unallocated; `edit`/`allocatedTo` keep `currentHubId` (RED) (`fleet/domain/VehicleHubTest.java`)
- [x] T022 [US2] Integration test `fleet/VehiclePlacementIT.java`: 6th vehicle on a capacity-5 hub refused, hub stays at 5 (AC2); IN_USE and other-organization hub → `VEHICLE_NOT_PLACEABLE` (the relocation-transit case is tested by WW-33, which adds the column and guard); repeat with same hub → unchanged (RED) (in `hub/HubCapacityIT.java` and the Cucumber `@RULE_PLACEMENT` scenarios)
- [x] T023 [US2] Concurrency test `fleet/VehiclePlacementConcurrencyIT.java`: 2 concurrent placements on the last place × 50 runs, plus 20 at once; exactly one success per free place; I1 on persisted rows (AC6) (RED) (`hub/HubConcurrencyIT.java` C-1)
- [x] T024 [US2] Implement `Vehicle.currentHubId`, shared primitives and `placeFromOperatorLocation` in `fleet/application/VehiclePlacementService.java`; `PUT /api/v1/vehicles/{id}/current-hub`
- [x] T025 [US2] Cucumber AC2, AC6 in `features/organization/hub-capacity.feature` (in `hubs.feature`)

---

## Phase 6: User Story 4 — tenant isolation (P1)

- [x] T026 [P] [US4] Two-organization API test (Cucumber AC5): read, list, place, change capacity on another organization's hub → 404, body equal to unknown id except `instance` (RED) (Cucumber AC5 scenarios)
- [x] T027 [US4] Negative control: T009 must fail when the `hub` policy is removed (record the run in the handoff when it happens) (run 2026-12-11, see handoff)

---

## Phase 7: User Story 5 — seed with real hubs (P2)

- [x] T028 [US5] Update `SyntheticDatasetTest` (moved package): 4 hubs with fixed ids and coordinates; distribution from research R6; no hub over capacity; no organization below BR23 or margin; 23 unallocated vehicles without hub and inactive (RED)
- [x] T029 [US5] Update `SyntheticDataLoaderIT`: new profile; hubs created before placement; placed vehicles active; idempotent re-run; fail-closed on mismatching content
- [x] T030 [US5] Implement the new seed profile and the seed-only internal path (no HTTP)

---

## Phase 8: Operator hub page

- [x] T031 [P] Playwright journey in `app/e2e/`: hub list, register, capacity change with refusal and `HUB_MARGIN_LOW` warning; axe check (adding `@axe-core/playwright` is a team dependency decision) (RED) (journey done; the axe check is pending the team's dependency decision)
- [x] T032 Implement `app/frontend/src/pages/Hubs.tsx` and route; errors and warnings as text with `role="alert"` / `role="status"` (`HubsPanel` in the fleet area)

---

## Phase 9: Polish and handoff

- [x] T033 OpenAPI assertions for hub routes and `HUB_*` codes in `api/OpenApiIT.java`
- [x] T034 Run `make test`, `make integration`, `make frontend-build`, `make e2e`; fill `qa/handoff-contract.md` with real results only
- [ ] T035 Ask the team to record the F12 outcome (ADR 0011 addendum is the team's decision)
- [x] T036 [P] Add the `currentHub` read to `fleet.api` (FR-021) with a unit test on the hub/no-hub cases; tell the WW-34 developer it exists so the technician list can switch to it (Developer contract, PR #105) (`VehicleHubs.placement`, tested in `HubCapacityIT`; WW-34 still to be told)

## Dependencies & order

- T003 before T006 and T024. T004–T006 first (day 1).
- Phase 3 before Phases 4–5. Phase 6 after 4–5. Phase 8 after Phase 4. Phase 7 after T008.
- Consumer tests (allocation, rule capacity, return, relocation, trip start calling this contract) are **not** tasks here; they belong to WW-13, WW-23, WW-88, WW-33 and WW-87.
- [P] tasks touch different files.
