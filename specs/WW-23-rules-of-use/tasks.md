> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see [spec.md](spec.md) status line.

# Tasks: WW-23 — Configure quotas and rules of use

**Input:** [spec.md](spec.md), [plan.md](plan.md), [data-model.md](data-model.md), [contracts/](contracts/), [test-strategy.md](test-strategy.md).
**Format:** `[ID] [P?] [Story] Description`. `[P]` = can run in parallel. US1 quota, US2 rules, US3 eligibility, US4 hub rule capacity, US5 access.
**Gate:** every implementation task is **blocked until spec approved**. *2026-12-12: implemented before that approval on the implementation owner's authorization (recorded process deviation, see [handoff.md](handoff.md)); §2.3 approval still pending.* Tasks that also wait on a pending decision or contract name it. Tests first where the QA Manual requires selective TDD (quotas).

## Phase 0 — Approval (not implementation)

- [ ] T001 PO answers: RQ-01..RQ-04 limits (XD-21); WW-153 confirmation of RQ-05, RQ-09; XD-07 General-at-0 consequence (option a or b); XD-09 type-eligibility preservation (BR4 clarification); RQ-08 deny-list and the Jira AC3 open-decision wording. Team sizes the story (RQ-16).
- [ ] T002 Agree `contracts/organization-api-rules-and-quota.md` with the WW-30/WW-31/WW-87 owner (snapshot, `lockQuota`, effective quota), WW-29, WW-24, WW-105 (`changeRuleCapacity`, count port, `organization.hub_margin`; `hub.rule_capacity` is WW-105's column), WW-118; agree quota initialization with WW-22 and WW-13; agree the `VehicleType` move with the fleet owner. Record each agreement in the PR.

## Phase 1 — Day-1 contract (blocked until spec approved and T002)

- [x] T003 *(done 2026-12-12; `UseRulesApi.rulesFor` returns `Optional`, `eligibleTypes` returns `Set<String>` through `VehicleTypeCatalogue`, see the contract)* [US1][US2][US3] Add `UseRulesApi`, `UseRules`, `DepartmentQuota`, `RuleDefaults` in `app/backend/src/main/java/pt/ua/workwheels/organization/api/`.
- [x] T004 *(done)* [US2] Unit test first: `RuleDefaults` equals the Table 3.1 Organisation-scope values in `doc/content/requirements/product-baseline.md` (`app/backend/src/test/java/pt/ua/workwheels/organization/api/RuleDefaultsTest.java`).
- [ ] T005 *(not done, deliberately: the fleet enum stays where it is; `organization.api.VehicleTypeCatalogue` is a port the fleet implements (`fleet/application/FleetVehicleTypes`), so there is one catalogue and no move. To be agreed with the fleet owner, T002)* [US3] Move `VehicleType` from `fleet/domain` to `organization/api`; update `fleet/domain/Vehicle.java` imports; existing fleet tests stay green (fleet owner agreement, T002).
- [x] T006 *(already covered by `ArchitectureTest`; still green)* Add ArchUnit rule: `organization.domain` has no Spring/JPA dependency (`ArchitectureTest.java`).

## Phase 2 — Foundational schema (blocked until spec approved; after WW-105's hub migration)

- [x] T007 *(done as `UseRulesIT` + `FlywayUpgradeIT`; the backfill-of-quota part is in V13 of the foundation)* Integration test first: two-tenant RLS on `use_rules` and `department_vehicle_type_restriction`; defaults row exists for an existing and a newly created client organization; backfilled `department.quota` equals F (`app/backend/src/test/java/pt/ua/workwheels/organization/UseRulesIsolationIT.java`). Add to `FlywayUpgradeIT`: with seeded vehicles before the migration, every backfilled quota equals its organization's F and is non-zero (catches a backfill that ran under RLS and counted 0).
- [x] T008 *(done: `V13__department_quota.sql` (foundation) + `V14__rules_of_use.sql`)* Migration `V<next free at rebase>__rules_of_use.sql`: `use_rules` + RLS + backfill; `department.quota` NOT NULL + backfill F under `SET LOCAL app.cross_organization = 'on'`; `department_vehicle_type_restriction` + RLS. No `hub` change: `hub.rule_capacity` comes from WW-105's migration.
- [x] T009a *(foundation `49b53a1`, see [foundation.md](foundation.md))* Every other writer of `department` applies the initial-quota rule once the column is `NOT NULL`: `organization/DevSeeder.java`, `organization/SyntheticDataLoader.java`, and the fixtures in `FlywayUpgradeIT` and `ProvisioningIT`; a test runs the seeder against the migrated schema (independent architecture review, [WW-153 register, "Engineering review and integration contracts"](https://github.com/Amorim3000/work-wheels/blob/WW-153-consolidated-review-decisions/doc/content/requirements/review-decisions-i4.md#engineering-review-and-integration-contracts-2026-12-11)).
- [x] T009b *(done)* Split a read-only `DepartmentQuotaQuery.quotaOf` from `UseRulesApi` for reporting (WW-24), so reporting never sees `lockQuota`.
- [x] T009 *(done: `Organizations.createClient`, `DevSeeder` and the synthetic loader call `UseRulesProvisioning.ensureDefaultRules`, insert-if-absent)* WW-23 owns the `department.quota` column and the initial-value rule (quota = F at creation, in `QuotaPolicy`). WW-23 edits `Organizations.createClient` to insert the defaults row and create General with quota = F (0) in the same transaction. WW-23 publishes the initial-quota rule; WW-22's department creation calls it in its transaction (WW-22 has its own FR/task; Developer contract with WW-22). T009 edits only `Organizations.createClient`, never WW-22 code. Dependency: WW-22's department creation needs WW-23's migration (the `department.quota` column).

## Phase 3 — US1 quota (P1) (blocked until spec approved; WW-105 count port available)

- [x] T010 *(done)* [US1] TDD: `QuotaPolicyTest` — 0 accepted, F accepted, F + 1 refused, negative refused; effective = min(configured, F) for F below, equal and above configured. Oracle values from BR2 and XD-07, approved independently before code.
- [x] T011 *(done)* [US1] `organization/domain/QuotaPolicy.java`.
- [x] T012 *(done, `UseRulesConcurrencyIT` C-1/C-2)* [US1] Integration test: `lockQuota` outside a transaction throws; inside, a concurrent quota update waits until commit; a quota update waits for a concurrent organization `FOR UPDATE` (allocation); independent transactions, synchronized start.
- [x] T013 *(done)* [US1] `UseRulesService`: `quotaOf`, `lockQuota`, `setQuota` (organization share → department update lock → F → validate → update).
- [ ] T014 *(blocked: needs WW-30 booking rows; stays in the test design)* [US1] Integration test AC5: quota lowered below use is saved and booking rows are unchanged (fixture rows inserted by the test; WW-30 tables once merged). This proves only the save; the refusal of new bookings is WW-30's test.
- [x] T015 *(done, `UseRulesIT.theEffectiveQuotaFollowsFWhileTheConfiguredValueIsKept`)* [US1] Integration test: F lowered below configured keeps configured and reports effective = F; F raised back recovers effective.

## Phase 4 — US2 rules (P1) (blocked until spec approved; product limits wait on RQ-01..RQ-04)

- [x] T016 *(done; product limits still wait on RQ-01..RQ-04)* [P] [US2] Unit tests: `RuleChange` technical domain per parameter, all-or-nothing. Product-limit boundary tests added after the PO answers.
- [x] T017 *(done)* [US2] `organization/domain/RuleChange.java`; `UseRulesService.rulesFor`, `updateRules` with optimistic `version`.
- [x] T018 *(done; C-4 too)* [US2] Integration test: stale `version` → 409; `rulesFor` returns new values and a new version.

## Phase 5 — US3 eligibility (P2) (blocked until spec approved; RQ-08 PO confirmation)

- [x] T019 *(done)* [P] [US3] Unit tests: `Eligibility` resolution — no restrictions, one restricted, all restricted, unknown type (pairwise set from test-strategy.md).
- [x] T020 *(done; RQ-08 still pending: the deny-list runs as the provisional behaviour)* [US3] `organization/domain/Eligibility.java`; `UseRulesService.eligibleTypes`, `setRestrictions` (department lock).

## Phase 6 — US4 hub rule capacity (P2) (blocked until spec approved; WW-105 merged)

- [x] T021 *(done: `UseRulesIT` + `UseRulesConcurrencyIT` C-5..C-8)* [US4] Integration tests: = physical saved, +1 refused; below occupancy refused; 0 on an empty hub; clear → effective = physical; §3.2.4 sums 80 / 79 / 70 / 60 / 59; added to WW-105's concurrency matrix (rule-capacity change vs placement and allocation).
- [x] T022 *(done)* [US4] `HubRuleCapacityService`: call WW-105's `HubCapacity.changeRuleCapacity(hubId, newRuleCapacityOrNull)` (it locks organization → hub, checks rule ≤ physical, occupancy and BR23, and writes the value); no WW-23 pre-check. Map `RULE_ABOVE_PHYSICAL` → `409 RULE_CAPACITY_ABOVE_PHYSICAL`, `BELOW_HUB_OCCUPANCY` → `409 HUB_CAPACITY_BELOW_OCCUPANCY`, `BELOW_ALLOCATED_FLEET` → `409 HUB_CAPACITY_BELOW_FLEET`, `ACCEPTED_WITH_MARGIN_WARNING` → saved with warning `HUB_MARGIN_LOW`, `HUB_NOT_FOUND` → 404.

## Phase 7 — US5 access and HTTP

- [x] T023 *(done as Cucumber AC6 outlines through HTTP)* [US5] Integration test: role × organization matrix for every endpoint in `contracts/rules-http-api.md` (401/403/404/OK), no data in B's 404.
- [x] T024 *(done; controller is `organization/adapter/web/RulesController.java`)* [US5] `organization/web/RulesController.java` + exception mapping (422/409 per XD-14, Problem Details `code`); route gates in `iam/SecurityConfiguration.java`.
- [x] T025 *(done: 71 runnable scenarios; `@needs_*` scenarios stay in the test design only)* [P] Cucumber features `app/backend/src/test/resources/features/organization/rules-of-use.feature` from traceability.md, tagged `@REQ_WW-23 @TEST_<key>` once QA creates the Tests.

## Phase 8 — Frontend (blocked until spec approved)

- [x] T026 *(done, `RulesOfUse.test.ts`)* [P] Component tests for the rules page (validation messages, warning announced, configured vs effective quota shown).
- [x] T027 *(done, `RulesOfUse.tsx` in `ClientArea`)* Rules-of-use page in the client area (`app/frontend/src/pages/`), reusing the `Areas.tsx` patterns.
- [x] T028 *(Playwright done in `rules-of-use.spec.ts`; axe not added: no axe dependency exists yet and adding one is ADR 0017 work outside WW-23)* Add axe to `app/e2e` if not yet present (ADR 0017); Playwright E2E for AC1, AC2, AC4 with an axe check at WCAG 2.2 AA.

## Phase 9 — Handoff

- [ ] T029 Run `make verify` and `make e2e`; fill `qa/handoff-contract.md`; list remaining pending decisions; one independent review. Human merges.

## Dependencies

T001 → T002 → Phase 1 → Phase 2 → Phases 3-5 (parallel; Phase 3 needs WW-105's count port) ; Phase 6 also needs WW-105 merged ; Phase 7 after 3-6 for the endpoints it exposes ; Phase 8 after Phase 7 ; T029 last. If split (RQ-16): part (a) = Phases 1-4 and the quota/rules parts of 7-8; part (b) = Phases 5-6 and the rest.
