> Status: Draft for review, not approved. Prepared 2026-12-07.

# Tasks: WW-23 — Configure quotas and rules of use

**Input:** [spec.md](spec.md), [plan.md](plan.md), [data-model.md](data-model.md), [contracts/](contracts/), [test-strategy.md](test-strategy.md).
**Format:** `[ID] [P?] [Story] Description`. `[P]` = can run in parallel. US1 quota, US2 rules, US3 eligibility, US4 hub rule capacity, US5 access.
**Gate:** every implementation task is **blocked until spec approved**. Tasks that also wait on an open decision name it. Tests first where the QA Manual requires TDD (quotas).

## Phase 0 — Approval (not implementation)

- [ ] T001 Review spec package; PO answers RQ-01..RQ-12; engineering answers RQ-13..RQ-15 with WW-105 and WW-22; team sizes the story (RQ-16).
- [ ] T002 Agree `contracts/organization-api-rules-and-quota.md` with the WW-30, WW-29, WW-87 and WW-24 owners; record the agreement in the PR.

## Phase 1 — Day-1 contract (blocked until spec approved and T002)

- [ ] T003 [US1][US2] Add `UseRulesApi`, `UseRules`, `DepartmentQuota` in `app/backend/src/main/java/pt/ua/workwheels/organization/api/`.
- [ ] T004 [US2] Unit test first: `RuleDefaults` equals the Table 3.1 values in `doc/content/requirements/product-baseline.md` (`app/backend/src/test/java/pt/ua/workwheels/organization/domain/RuleDefaultsTest.java`).
- [ ] T005 [US2] Add `organization/domain/RuleDefaults.java`.
- [ ] T006 Add ArchUnit rule: `organization.domain` has no Spring/JPA dependency (`ArchitectureTest.java`).

## Phase 2 — Foundational schema (blocked until spec approved; RQ-07, RQ-11, RQ-15 decided; after WW-105 migration if RQ-11 option a)

- [ ] T007 Integration test first: two-tenant RLS on `use_rules` and `department_vehicle_type`; defaults row exists for an existing and a newly created client organization (`app/backend/src/test/java/pt/ua/workwheels/organization/UseRulesIsolationIT.java`).
- [ ] T008 Migration `V<next free at merge>__rules_of_use.sql` (V9 is taken by PR #84): `use_rules` + RLS + backfill; `department.quota`; `department_vehicle_type` + RLS; `hub.rule_capacity` if agreed.
- [ ] T009 `Organizations.createClient` inserts the defaults row in the same transaction.

## Phase 3 — US1 quota (P1) (blocked until spec approved; RQ-07, RQ-14)

- [ ] T010 [US1] TDD: `QuotaPolicyTest` boundaries (allocated accepted, +1 refused, lower bound per RQ-07); keep RED and GREEN evidence.
- [ ] T011 [US1] `organization/domain/QuotaPolicy.java`.
- [ ] T012 [US1] Integration test: `lockQuota` requires a transaction; holds the row against a concurrent quota update (two transactions, synchronized start).
- [ ] T013 [US1] `UseRulesService`: `quotaOf`, `lockQuota`, `setQuota` (lock row, read allocated count per RQ-14, validate, update).
- [ ] T014 [US1] Integration test AC5: quota lowered below use is saved and booking rows are unchanged (fixture rows; switch to WW-30 tables when merged).

## Phase 4 — US2 rules (P1) (blocked until spec approved; RQ-01..RQ-05, RQ-10)

- [ ] T015 [P] [US2] Unit tests: `RuleChange` limits per parameter, all-or-nothing.
- [ ] T016 [US2] `organization/domain/RuleChange.java`; `UseRulesService.rulesFor`, `updateRules` with optimistic `version`.
- [ ] T017 [US2] Integration test: stale `version` → conflict; `rulesFor` returns new values and new version.

## Phase 5 — US3 eligibility (P2) (blocked until spec approved; RQ-08, RQ-13)

- [ ] T018 [P] [US3] Unit tests: `Eligibility` resolution including empty configuration (pairwise set from test-strategy.md).
- [ ] T019 [P] [US3] Parity test: DB type constraint equals `fleet.domain.VehicleType` values (test code may read both modules).
- [ ] T020 [US3] `organization/domain/Eligibility.java`; `UseRulesService.eligibleTypes`, `setEligibleTypes`.

## Phase 6 — US4 hub rule capacity (P2) (blocked until spec approved; WW-105 merged; RQ-06, RQ-11; F12 decided)

- [ ] T021 [US4] Integration tests: = physical saved, +1 refused; §3.2.4 example 80 / 70 (warning) / 59 (refused); RQ-06 case; runs inside WW-105's concurrency matrix.
- [ ] T022 [US4] `HubRuleCapacityService`: physical bound, then WW-105's BR23 check under WW-105's lock (per WW-105 plan); return warning.

## Phase 7 — US5 access and HTTP (blocked until spec approved; RQ-12)

- [ ] T023 [US5] Integration test: role × organization matrix for every endpoint in `contracts/rules-http-api.md` (401/403/404/OK), no data in B's 404.
- [ ] T024 [US5] `organization/web/RulesController.java` + exception mapping (422/409, Problem Details `code`); route gates in `iam/SecurityConfiguration.java`.
- [ ] T025 [P] Cucumber features `app/backend/src/test/resources/features/organization/rules-of-use.feature` from traceability.md, tagged `@REQ_WW-23 @TEST_<key>` once QA creates the Tests.

## Phase 8 — Frontend (blocked until spec approved)

- [ ] T026 [P] Component tests for the rules page (validation messages, warning announced).
- [ ] T027 Rules-of-use page in the client area (`app/frontend/src/pages/`), reusing the `Areas.tsx` patterns.
- [ ] T028 Add axe to `app/e2e` if not yet present (ADR 0017); Playwright E2E for AC1, AC2, AC4 with an axe check at WCAG 2.2 AA.

## Phase 9 — Handoff

- [ ] T029 Run `make verify` and `make e2e`; fill `qa/handoff-contract.md`; list remaining open decisions; one independent review. Human merges.

## Dependencies

T001 → T002 → Phase 1 → Phase 2 → Phases 3-5 (parallel) ; Phase 6 also needs WW-105 ; Phase 7 after 3-6 for the endpoints it exposes ; Phase 8 after Phase 7 ; T029 last. If split (RQ-16): part (a) = Phases 1-4 and the quota/rules parts of 7-8; part (b) = Phases 5-6 and the rest.
