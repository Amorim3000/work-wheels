> Status: Draft for review, not approved. Prepared 2026-12-07.

# Tasks: WW-22 — Manage departments and employees

**Input**: [spec.md](spec.md), [plan.md](plan.md), [data-model.md](data-model.md), [contracts/](contracts/), [test-strategy.md](test-strategy.md).

**All implementation tasks are blocked until the spec is approved** and the blocking questions in [review-questions.md](review-questions.md) (Q1, Q4, Q6, Q10) are decided. Tests first where the QA Manual requires TDD (BR19).

Format: `[ID] [P?] [Story] Description`. `[P]` = parallelizable.

## Phase 1: Setup

- [ ] T001 Rebase on `main`; record which of WW-85, WW-86, PR #84 (V9) and WW-30 have merged; pick the next free Flyway version.
- [ ] T002 Agree the BR19 ordering note in `contracts/organization-api.md` §2 with the WW-30 owner (Q5); record the outcome in the PR.

## Phase 2: Foundational (blocked until spec approved)

- [ ] T003 [P] Write `RoleGrantPolicyTest` in `app/backend/src/test/java/pt/ua/workwheels/organization/domain/RoleGrantPolicyTest.java` from the Q1 decision table (RED).
- [ ] T004 Implement `RoleGrantPolicy` in `app/backend/src/main/java/pt/ua/workwheels/organization/domain/RoleGrantPolicy.java`; make `InvitationService.authorize` use it without changing its behaviour (`ProvisioningIT` stays green).
- [ ] T005 Write a regression IT that runs `/api/v1/me` and an admin invitation with RLS enabled on `department` (RED), in `app/backend/src/test/java/pt/ua/workwheels/organization/OrganizationTenantIsolationIT.java`.
- [ ] T006 Migration `V<next>__department_row_level_security.sql` (ENABLE, FORCE, policy as `vehicle_tenant`; membership per Q10); wrap identity lookups in `TenantContext.system(...)` (research R6) until T005 is GREEN.
- [ ] T007 [P] Add `DepartmentRef`, `DepartmentQuery`, `MembershipService.bookingDepartmentOf` to `organization/api` per `contracts/organization-api.md`.

## Phase 3: US1 create and list departments (P1)

- [ ] T008 [P] [US1] Cucumber AC1 scenario in `app/backend/src/test/resources/features/organization/departments.feature` and steps in `acceptance/OrganizationSteps.java`.
- [ ] T009 [P] [US1] `DepartmentsIT`: create, list, duplicate 409, concurrent duplicate.
- [ ] T010 [US1] `Departments.java` and the `/departments` routes in `organization/web/MembershipController.java`; gates in `iam/SecurityConfiguration.java`.

## Phase 4: US2 and US4 placement with explicit roles, no duplicates (P1/P2)

- [ ] T011 [P] [US2] Cucumber AC2 and AC4 scenarios.
- [ ] T012 [P] [US2] `PlacementIT`: exact role set, one department across rows, next-request effect, repeated and concurrent PUT.
- [ ] T013 [US2] `JdbcMembershipService.place(...)` with `FOR UPDATE`, `ON CONFLICT DO NOTHING`; `/memberships` routes; last-manager guard per Q7.

## Phase 5: US3 BR19 (P1)

- [ ] T014 [US3] BR19 rule unit test first (RED kept as evidence), then `bookingDepartmentOf` (GREEN).
- [ ] T015 [US3] `Br19TransferIT` and the AC3 Cucumber scenario with bookings from WW-30's table (blocked by WW-30, Q6).

## Phase 6: US5 two-tenant isolation (P1)

- [ ] T016 [US5] Complete `OrganizationTenantIsolationIT` and the AC5 Cucumber scenario per test-strategy.md; statuses per Q9.

## Phase 7: Frontend

- [ ] T017 [P] Departments and Members panels in `app/frontend/src/pages/Areas.tsx` `ClientArea`; error texts per `code`.
- [ ] T018 Playwright `app/e2e/tests/departments.spec.ts`, axe check when the dependency exists.

## Phase 8: Polish

- [ ] T019 OpenAPI shows the new routes with the problem schema (`OpenApiIT`).
- [ ] T020 Run `make verify` and `make e2e`; fill `qa/handoff-contract.md` with real results; tag scenarios with the QA-created `@TEST_WW-<n>` keys.

## Dependencies

T001 → T002; T003 → T004; T005 → T006; T004, T006, T007 → Phases 3-6; T015 needs WW-30 merged; T017 → T018; all → T020.
