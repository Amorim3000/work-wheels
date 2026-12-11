> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-15, XD-08, Q14; developer contracts XD-16, XD-17.

# Tasks: WW-22 — Manage departments and employees

**Input**: [spec.md](spec.md), [plan.md](plan.md), [data-model.md](data-model.md), [contracts/](contracts/), [test-strategy.md](test-strategy.md).

**All implementation tasks are blocked until the spec is approved.** Start conditions: integration order in plan.md (WW-86 `account` migration first; lock target, XD-17, XD-20); WW-23's migration before department creation (DEC-20); ADR amendment for local role authority accepted before T010 (DEC-09). Tasks touching DEC-08, DEC-10 or Q14 follow the PO answer; until then they implement the provisional behaviour written in the contract. Tests first where the QA Manual requires TDD (BR19, role policy, last-manager guard).

Format: `[ID] [P?] [Story] Description`. `[P]` = parallelizable.

## Phase 1: Setup and coordination

- [ ] T001 Rebase on `main`; record which of WW-85, WW-86, WW-30 and PR #84 have merged; take the next free Flyway numbers for the migrations named in plan.md.
- [ ] T002 Agree the XD-17 lock order (`account → membership`, `account → organization`, booking takes `account` FOR SHARE) with the WW-30 developer and WW-86; record the outcome in the PR.
- [ ] T003 Agree with WW-86 the shared membership service signature, the ownership split (spec.md → Dependencies), the shared refusal code set (contracts/departments-api.md), the `account` profile and status fields used by the member list (DEC-16, DEC-19) and the Q14 refusal (`409 LAST_ROLE`). Agree with WW-23 the initial-quota rule call (DEC-20).

## Phase 2: Foundational

- [ ] T004 [P] Write `MembershipPolicyTest` in `app/backend/src/test/java/pt/ua/workwheels/organization/domain/MembershipPolicyTest.java`: full actor × role table from XD-15, self-change refused, ADMIN never assignable (RED).
- [ ] T005 Implement `MembershipPolicy` in `app/backend/src/main/java/pt/ua/workwheels/organization/domain/MembershipPolicy.java`; make `InvitationService.authorize` use it without changing its behaviour (`ProvisioningIT` stays green).
- [ ] T006 Write a regression IT that runs sign-in, `/api/v1/me`, an admin invitation and the four bounded admin reads of research R6 (WW-86 account/invitation list, ADMIN/FLEET_MANAGER role-change target lookup, ADMIN `GET /api/v1/organizations`, deactivation target lookup) with RLS enabled on the four organization tables (RED); each admin read must return rows, in `app/backend/src/test/java/pt/ua/workwheels/organization/OrganizationTenantIsolationIT.java`.
- [ ] T007 Migration `organization_tables_row_level_security` (ENABLE, FORCE, policy as V7 on `organization`, `department`, `membership`, `invitation`); bounded system scope for the listed identity lookups (research R6) until T006 is GREEN.
- [ ] T008 [P] Add `DepartmentRef`, `DepartmentQuery`, `MembershipService.bookingDepartmentOf` to `organization/api` per `contracts/organization-api.md`.
- [ ] T009 Write `LastClientManagerIT` (RED): sequential and concurrent removal of the last two client managers through the shared service; then implement the guard (`account → organization`, `409 LAST_CLIENT_MANAGER`). Behaviour per DEC-08, pending PO approval.
- [ ] T010 With WW-85/WW-86, after the ADR amendment: local memberships as the role authority on every request (DEC-09); test an added role and a removed role on the next request, for session and bearer.

## Phase 3: US1 create and list departments (P1)

- [ ] T011 [P] [US1] Cucumber AC1 scenario in `app/backend/src/test/resources/features/organization/departments.feature` and steps in `acceptance/OrganizationSteps.java`.
- [ ] T012 [P] [US1] `DepartmentsIT`: create, list, duplicate 409 (also case-only), concurrent duplicate, 422 on blank or 121 characters.
- [ ] T013 [US1] Migration `department_name_case_insensitive_unique`; `Departments.java` and the `/departments` routes in `organization/web/MembershipController.java`; gates in `iam/SecurityConfiguration.java`.
- [ ] T013a [US1] Department quota at creation (DEC-20, after WW-23's migration): test first that a new department gets quota = F, also when F changes concurrently (allocation racing creation); then lock the organization row `FOR SHARE`, read F through WW-23's initial-quota rule, insert with quota = F.

## Phase 4: US2 and US4 placement with the employee role, no duplicates (P1/P2)

- [ ] T014 [P] [US2] Cucumber AC2 and AC4 scenarios.
- [ ] T015 [P] [US2] `PlacementIT`: exact role set, other roles untouched, one department across rows, repeated and concurrent PUT, `403 TARGET_NOT_ALLOWED` for non-`EMPLOYEE` roles and self, `409 ACCOUNT_DEACTIVATED` for a deactivated member (listed as `DEACTIVATED`), `404 DEPARTMENT_NOT_FOUND` for a foreign `departmentId` in the body, Q14 refusal.
- [ ] T016 [US2] `JdbcMembershipService.place(...)` and the shared role-change method (locks `account → membership`, `ON CONFLICT DO NOTHING`); `/memberships` routes.

## Phase 5: US3 BR19 (P1)

- [ ] T017 [US3] BR19 rule unit test first (RED kept as evidence), then `bookingDepartmentOf` (GREEN); `PlacementIT` asserts a placement writes only `membership`.
- [ ] T018 [US3] `Br19TransferIT` and the AC3 Cucumber scenario against the real WW-30 implementation (blocked by WW-30). AC3 is not declared verified before this runs.
- [ ] T019 [US3] Move-versus-booking concurrency test (blocked by WW-30 and T002).
- [ ] T020 [US2] DEC-10 (XD-15c): removing `EMPLOYEE` cancels bookings not yet started (future and open start window) through WW-86's `PersonBookingsPort` (implemented by `booking`), and refuses with `409 ACTIVE_TRIP` while a trip is in progress; tests first (blocked by WW-30/WW-31/WW-87 and PO approval). WW-22 owns these tests; WW-86 has none.

## Phase 6: US5 two-tenant isolation (P1)

- [ ] T021 [US5] Complete `OrganizationTenantIsolationIT` and the AC5 Cucumber scenario per test-strategy.md (404 same body as unknown id; operator + client-manager caller stays in his organization).

## Phase 7: Frontend

- [ ] T022 [P] Departments and Members panels in `app/frontend/src/pages/Areas.tsx` `ClientArea` (name and e-mail shown, not subject; deactivated members marked "Deactivated", read-only); error texts per `code`.
- [ ] T023 Playwright `app/e2e/tests/departments.spec.ts`, axe check when the dependency exists; pages built as `SectionedArea` sections once PR #79 is merged (DEC-23).
- [ ] T023a Give the #108 developer a multi-role seed identity (EMPLOYEE plus CLIENT_MANAGER) and tell them the membership change exists, so `refreshProfile()` and the `/me` review (DEC-22) have a real case.

## Phase 8: Polish

- [ ] T024 OpenAPI shows the new routes with the problem schema (`OpenApiIT`).
- [ ] T025 Run `make verify` and `make e2e`; fill `qa/handoff-contract.md` with real results; tag scenarios with the QA-created `@TEST_WW-<n>` keys.

## Dependencies

T001 → T002, T003; T004 → T005; T006 → T007; T005, T007, T008 → Phases 3-6; T009 and T016 need the WW-86 `account` table; T013a needs WW-23's migration; T010 needs the ADR amendment; T018, T019 need WW-30 merged; T020 needs WW-30/WW-31 and the PO answer on DEC-10; T022 → T023; all → T025.
