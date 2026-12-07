> Status: Draft for review, not approved. Prepared 2026-12-07.

# Tasks: WW-24 — Department usage vs quota

**Input:** [spec.md](spec.md), [plan.md](plan.md), [research.md](research.md), [data-model.md](data-model.md), [contracts/](contracts/), [test-strategy.md](test-strategy.md)

**Every implementation task is blocked until the spec is approved.** Each task also lists the dependency that has to land first. Tests come first: the QA Manual requires TDD for domain rules, and here that means the BR2/BR19 counting, the levels and the period handling.

Format: `[ID] [P?] [Story] Description`

## Phase 0: Decisions (not code)

- [ ] T001 The PO decides Q1 (which states count), Q2 (historical measure), Q5 (over-quota display) and Q6 (roles), and the decisions are recorded in spec.md Clarifications as tier (a) or (b).
- [ ] T002 The team agrees Q8 (WW-90 owns "utilization") and Q9 (the `booking.api` count operation) with the owners of WW-90 and WW-30.
- [ ] T003 The team and PO decide whether to split the story (Q4), and Jira is updated by a human.
- [ ] T004 QA splits umbrella WW-39 into per-criterion Tests, adding AC4 and fixing case 4's wording (I-1, I-2).

## Phase 1: Setup (blocked until the spec is approved)

- [ ] T005 Create the package skeleton `app/backend/src/main/java/pt/ua/workwheels/reporting/{domain,application,adapter/web}`. If WW-89 or WW-90 has already created it, reuse theirs. Add an ArchUnit rule to `app/backend/src/test/java/pt/ua/workwheels/ArchitectureTest.java`: `reporting` depends only on other modules' `api` packages, and `reporting.domain` has no Spring or JPA imports.
- [ ] T006 [P] Add `@axe-core/playwright` to `app/e2e`, unless another story has already added it.

## Phase 2: Foundational (blocked until WW-22, WW-23 and WW-30 publish their contracts)

- [ ] T007 Check that the `organization.api` department list (WW-22) and quota query (WW-23) exist and are tenant-scoped, and that `department` has RLS or an explicit filter (I-5).
- [ ] T008 Check that the `booking.api` simultaneous-count query (WW-30) exists and uses the BR2 predicate, with bookings attributed by their stored department (BR19).
- [ ] T009 Build the shared synthetic fixture from test-strategy.md (organizations A and B, the transfer, the boundary bookings) as test data under `app/backend/src/test/...`.

## Phase 3: User story 1, current use (P1)

**Blocked by:** spec approval, T001 (Q1, Q5, Q6), and T007–T009.

### Tests first

- [ ] T010 [P] [US1] Unit tests in `reporting/domain` for: the level at quota − 1, quota and quota + 1; every department listed once; 0 for a department with no rows; a quota that is not set (Q7).
- [ ] T011 [P] [US1] Cucumber `app/backend/src/test/resources/features/reporting/department-usage.feature`, scenarios 1–4 tagged `@REQ_WW-24`.
- [ ] T012 [P] [US1] Integration test: the API on the fixture compared with the hand-counted oracle (AC1, AC3, AC4), including the BR19 transfer.
- [ ] T013 [P] [US1] Two-tenant integration test through HTTP as `workwheels_app` (AC5), covering roles 401/403 and an ignored `organizationId` parameter.
- [ ] T014 [US1] Cross-check integration test: the view shows `FULL` exactly when booking refuses with `QUOTA_EXCEEDED` (needs WW-30).
- [ ] T015 [P] [US1] A read is not blocked by a booking transaction that holds the department row lock.

### Implementation

- [ ] T016 [US1] `reporting/domain`: `DepartmentUsage` and `UsageLevel`.
- [ ] T017 [US1] `reporting/application`: a read-only query that calls `organization.api` and `booking.api` in one read-only transaction.
- [ ] T018 [US1] `reporting/adapter/web`: `GET /api/v1/department-usage`, the role check, Problem Details, and OpenAPI annotations.
- [ ] T019 [US1] Frontend `app/frontend/src/pages/DepartmentUsage.tsx`, rendered in `ClientArea` (`Areas.tsx:209-219`), with a component test, the full or over level shown as text, an empty state and an "unavailable" state.
- [ ] T020 [US1] Playwright `app/e2e/tests/department-usage.spec.ts` with axe and an assertion on the text label.

## Phase 4: User story 2, historical use (P2)

**Blocked by:** spec approval, T001 (Q2 and Q3), WW-88's completed-trips contract, and T002 (Q8).

- [ ] T021 [P] [US2] Unit tests: period validation; clipping or attribution as decided in Q2; trips that cross a boundary.
- [ ] T022 [P] [US2] Cucumber scenario 5, `@REQ_WW-24`.
- [ ] T023 [P] [US2] Integration test on the historical fixture, covering a transferred employee and organization B's trips in the same period.
- [ ] T024 [US2] The domain and application changes for the period. Reuse the shared trip-clipping helper if WW-90 has built it (Q8).
- [ ] T025 [US2] Extend the endpoint with `from` and `to` (422 on invalid input). The frontend gets a period selector, states the period, and keeps the figure separate from current use.

## Phase 5: Polish

- [ ] T026 k6 SLO5 scenario in the WW-84 setup: p95 below 800 ms with 25 virtual users.
- [ ] T027 Handoff per `qa/handoff-contract.md`. Leave the Xray links "to be created by QA" until QA creates the Tests. Record executions only when they actually ran.

## Dependencies and execution order

WW-105 (hubs) comes first, then WW-23 (quotas), WW-29 and WW-30 (bookings). WW-22 (department list) is needed as well. Once these exist, Phase 2 and Phase 3 can run. Phase 4 additionally needs WW-87, WW-88 and Q2. Phase 0 can start immediately. US1 does not depend on US2.
