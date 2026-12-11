> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see [spec.md](spec.md) status line.

# Tasks: WW-23 — Configure quotas and rules of use

**Input:** [spec.md](spec.md), [plan.md](plan.md), [data-model.md](data-model.md), [contracts/](contracts/), [test-strategy.md](test-strategy.md).
**Format:** `[ID] [P?] [Story] Description`. `[P]` = can run in parallel. US1 quota, US2 rules, US3 eligibility, US4 hub rule capacity, US5 access.
**Gate:** every implementation task is **blocked until spec approved**. Tasks that also wait on a pending decision or contract name it. Tests first where the QA Manual requires selective TDD (quotas).

## Phase 0 — Approval (not implementation)

- [ ] T001 PO answers: RQ-01..RQ-04 limits (XD-21); WW-153 confirmation of RQ-05, RQ-09; XD-07 General-at-0 consequence (option a or b); XD-09 type-eligibility preservation (BR4 clarification); RQ-08 deny-list and the Jira AC3 open-decision wording. Team sizes the story (RQ-16).
- [ ] T002 Agree `contracts/organization-api-rules-and-quota.md` with the WW-30/WW-31/WW-87 owner (snapshot, `lockQuota`, effective quota), WW-29, WW-24, WW-105 (`changeRuleCapacity`, count port, `organization.hub_margin`; `hub.rule_capacity` is WW-105's column), WW-118; agree quota initialization with WW-22 and WW-13; agree the `VehicleType` move with the fleet owner. Record each agreement in the PR.

## Phase 1 — Day-1 contract (blocked until spec approved and T002)

- [ ] T003 [US1][US2][US3] Add `UseRulesApi`, `UseRules`, `DepartmentQuota`, `RuleDefaults` in `app/backend/src/main/java/pt/ua/workwheels/organization/api/`.
- [ ] T004 [US2] Unit test first: `RuleDefaults` equals the Table 3.1 Organisation-scope values in `doc/content/requirements/product-baseline.md` (`app/backend/src/test/java/pt/ua/workwheels/organization/api/RuleDefaultsTest.java`).
- [ ] T005 [US3] Move `VehicleType` from `fleet/domain` to `organization/api`; update `fleet/domain/Vehicle.java` imports; existing fleet tests stay green (fleet owner agreement, T002).
- [ ] T006 Add ArchUnit rule: `organization.domain` has no Spring/JPA dependency (`ArchitectureTest.java`).

## Phase 2 — Foundational schema (blocked until spec approved; after WW-105's hub migration)

- [ ] T007 Integration test first: two-tenant RLS on `use_rules` and `department_vehicle_type_restriction`; defaults row exists for an existing and a newly created client organization; backfilled `department.quota` equals F (`app/backend/src/test/java/pt/ua/workwheels/organization/UseRulesIsolationIT.java`). Add to `FlywayUpgradeIT`: with seeded vehicles before the migration, every backfilled quota equals its organization's F and is non-zero (catches a backfill that ran under RLS and counted 0).
- [ ] T008 *(quota part done as `V13__department_quota.sql`, foundation `49b53a1`; `use_rules` and restrictions still to do, see [foundation.md](foundation.md))* Migration `V<next free at rebase>__rules_of_use.sql`: `use_rules` + RLS + backfill; `department.quota` NOT NULL + backfill F under `SET LOCAL app.cross_organization = 'on'`; `department_vehicle_type_restriction` + RLS. No `hub` change: `hub.rule_capacity` comes from WW-105's migration.
- [x] T009a *(foundation `49b53a1`, see [foundation.md](foundation.md))* Every other writer of `department` applies the initial-quota rule once the column is `NOT NULL`: `organization/DevSeeder.java`, `organization/SyntheticDataLoader.java`, and the fixtures in `FlywayUpgradeIT` and `ProvisioningIT`; a test runs the seeder against the migrated schema (independent architecture review, [WW-153 register, "Engineering review and integration contracts"](https://github.com/Amorim3000/work-wheels/blob/WW-153-consolidated-review-decisions/doc/content/requirements/review-decisions-i4.md#engineering-review-and-integration-contracts-2026-12-11)).
- [ ] T009b Split a read-only `DepartmentQuotaQuery.quotaOf` from `UseRulesApi` for reporting (WW-24), so reporting never sees `lockQuota`.
- [ ] T009 *(General with quota = F done in foundation `49b53a1`; the `use_rules` defaults row is still to do)* WW-23 owns the `department.quota` column and the initial-value rule (quota = F at creation, in `QuotaPolicy`). WW-23 edits `Organizations.createClient` to insert the defaults row and create General with quota = F (0) in the same transaction. WW-23 publishes the initial-quota rule; WW-22's department creation calls it in its transaction (WW-22 has its own FR/task; Developer contract with WW-22). T009 edits only `Organizations.createClient`, never WW-22 code. Dependency: WW-22's department creation needs WW-23's migration (the `department.quota` column).

## Phase 3 — US1 quota (P1) (blocked until spec approved; WW-105 count port available)

- [ ] T010 [US1] TDD: `QuotaPolicyTest` — 0 accepted, F accepted, F + 1 refused, negative refused; effective = min(configured, F) for F below, equal and above configured. Oracle values from BR2 and XD-07, approved independently before code.
- [ ] T011 [US1] `organization/domain/QuotaPolicy.java`.
- [ ] T012 [US1] Integration test: `lockQuota` outside a transaction throws; inside, a concurrent quota update waits until commit; a quota update waits for a concurrent organization `FOR UPDATE` (allocation); independent transactions, synchronized start.
- [ ] T013 [US1] `UseRulesService`: `quotaOf`, `lockQuota`, `setQuota` (organization share → department update lock → F → validate → update).
- [ ] T014 [US1] Integration test AC5: quota lowered below use is saved and booking rows are unchanged (fixture rows inserted by the test; WW-30 tables once merged). This proves only the save; the refusal of new bookings is WW-30's test.
- [ ] T015 [US1] Integration test: F lowered below configured keeps configured and reports effective = F; F raised back recovers effective.

## Phase 4 — US2 rules (P1) (blocked until spec approved; product limits wait on RQ-01..RQ-04)

- [ ] T016 [P] [US2] Unit tests: `RuleChange` technical domain per parameter, all-or-nothing. Product-limit boundary tests added after the PO answers.
- [ ] T017 [US2] `organization/domain/RuleChange.java`; `UseRulesService.rulesFor`, `updateRules` with optimistic `version`.
- [ ] T018 [US2] Integration test: stale `version` → 409; `rulesFor` returns new values and a new version.

## Phase 5 — US3 eligibility (P2) (blocked until spec approved; RQ-08 PO confirmation)

- [ ] T019 [P] [US3] Unit tests: `Eligibility` resolution — no restrictions, one restricted, all restricted, unknown type (pairwise set from test-strategy.md).
- [ ] T020 [US3] `organization/domain/Eligibility.java`; `UseRulesService.eligibleTypes`, `setRestrictions` (department lock).

## Phase 6 — US4 hub rule capacity (P2) (blocked until spec approved; WW-105 merged)

- [ ] T021 [US4] Integration tests: = physical saved, +1 refused; below occupancy refused; 0 on an empty hub; clear → effective = physical; §3.2.4 sums 80 / 79 / 70 / 60 / 59; added to WW-105's concurrency matrix (rule-capacity change vs placement and allocation).
- [ ] T022 [US4] `HubRuleCapacityService`: call WW-105's `HubCapacity.changeRuleCapacity(hubId, newRuleCapacityOrNull)` (it locks organization → hub, checks rule ≤ physical, occupancy and BR23, and writes the value); no WW-23 pre-check. Map `RULE_ABOVE_PHYSICAL` → `409 RULE_CAPACITY_ABOVE_PHYSICAL`, `BELOW_HUB_OCCUPANCY` → `409 HUB_CAPACITY_BELOW_OCCUPANCY`, `BELOW_ALLOCATED_FLEET` → `409 HUB_CAPACITY_BELOW_FLEET`, `ACCEPTED_WITH_MARGIN_WARNING` → saved with warning `HUB_MARGIN_LOW`, `HUB_NOT_FOUND` → 404.

## Phase 7 — US5 access and HTTP

- [ ] T023 [US5] Integration test: role × organization matrix for every endpoint in `contracts/rules-http-api.md` (401/403/404/OK), no data in B's 404.
- [ ] T024 [US5] `organization/web/RulesController.java` + exception mapping (422/409 per XD-14, Problem Details `code`); route gates in `iam/SecurityConfiguration.java`.
- [ ] T025 [P] Cucumber features `app/backend/src/test/resources/features/organization/rules-of-use.feature` from traceability.md, tagged `@REQ_WW-23 @TEST_<key>` once QA creates the Tests.

## Phase 8 — Frontend (blocked until spec approved)

- [ ] T026 [P] Component tests for the rules page (validation messages, warning announced, configured vs effective quota shown).
- [ ] T027 Rules-of-use page in the client area (`app/frontend/src/pages/`), reusing the `Areas.tsx` patterns.
- [ ] T028 Add axe to `app/e2e` if not yet present (ADR 0017); Playwright E2E for AC1, AC2, AC4 with an axe check at WCAG 2.2 AA.

## Phase 9 — Handoff

- [ ] T029 Run `make verify` and `make e2e`; fill `qa/handoff-contract.md`; list remaining pending decisions; one independent review. Human merges.

## Dependencies

T001 → T002 → Phase 1 → Phase 2 → Phases 3-5 (parallel; Phase 3 needs WW-105's count port) ; Phase 6 also needs WW-105 merged ; Phase 7 after 3-6 for the endpoints it exposes ; Phase 8 after Phase 7 ; T029 last. If split (RQ-16): part (a) = Phases 1-4 and the quota/rules parts of 7-8; part (b) = Phases 5-6 and the rest.
