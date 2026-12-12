> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-07, XD-19, XD-22, PO-24-1 to PO-24-4; developer contracts with WW-30, WW-23, WW-22, WW-88.

# Tasks: WW-24 — Department usage vs quota

**Input:** [spec.md](spec.md), [plan.md](plan.md), [research.md](research.md), [data-model.md](data-model.md), [contracts/](contracts/), [test-strategy.md](test-strategy.md)

**Every implementation task is blocked until the spec is approved.** Each phase lists what must land first. Tests come first for domain rules (QA Manual, selective TDD): state and percentage, period conversion, clipping and trip counting.

Format: `[ID] [P?] [Phase] Description`

## Phase 0: Approvals and contracts (not code)

- [ ] T001 PO (Afonso Amorim) approves or changes PO-24-1 to PO-24-4 and XD-19; outcomes recorded in review-questions.md and spec Clarifications.
- [ ] T002 Agree with the WW-30 developer (Afonso Amorim): a `booking.api` read of quota usage per department at an instant, using the BR2 enforcement predicate, attributed by the stored department. *Open (2026-12-12): proposed in contracts/booking-reads.PROPOSED.md, not agreed.*
- [ ] T003 Confirm with the WW-23 owner that WW-23's `UseRulesApi.quotaOf(departmentId)` → `DepartmentQuota{configuredQuota, allocatedVehicles, effectiveQuota}` (WW-23 contract, commit f8bf3c0) is the quota read WW-24 uses (XD-07).
- [ ] T004 Agree with the WW-88 owner: a `booking.api` read of Completed trips overlapping a period, with actual start/end and booking department. *Open (2026-12-12): proposed in contracts/booking-reads.PROPOSED.md, not agreed.*
- [ ] T005 QA splits umbrella WW-39 into per-criterion Tests, adds AC4 and rewords case 4 (I-1, I-2). Jira is changed only by humans through the team process.

## Phase 1 setup (after spec approval)

- [x] T006 Reuse WW-26's `reporting` module (PR #107) and extend its `ReportingArchitectureTest`: the department-usage service depends only on `organization.api` and `booking.api`, has no Spring/JPA in `reporting.domain`, and does not depend on the other dashboard services. *Done 2026-12-12: booking is consumed through ports in `reporting/domain`; no `booking.api` yet.*
- [x] T007 [P] Add `@axe-core/playwright` to `app/e2e` unless another story already did. *Done 2026-12-12: already in `app/e2e`.*

## Phase 1: Current quota usage (AC1, AC3, AC4, AC5)

**Blocked by:** spec approval, T002, T003, WW-22 department list with RLS, WW-30 bookings.

Tests first:
- [x] T008 [P] [P1] Unit tests `reporting/domain`: state at usage = eff − 1, eff, eff + 1; effective 0 with usage 0 and 2; percentage 133.3 uncapped and absent at 0; configured shown only when ≠ effective; every department once; 0 for a department with no rows.
- [ ] T009 [P] [P1] Cucumber `app/backend/src/test/resources/features/reporting/department-usage.feature`, scenarios 1–4 (`@REQ_WW-24`). *Open (2026-12-12): only the unavailable state and the roles; scenarios 1–4 wait for booking.*
- [ ] T010 [P] [P1] Integration test on the shared fixture (test-strategy.md) vs the hand-counted oracle (AC1, AC3, AC4), including the BR19 transfer and the effective-quota row.
- [x] T011 [P] [P1] Two-tenant HTTP test as `workwheels_app` (AC5): 401, 403 per role, `organizationId` parameter ignored.
- [ ] T012 [P1] Cross-check with WW-30 enforcement (test-strategy.md).
- [x] T013 [P] [P1] The view answers while a booking transaction holds the department row lock.
- [x] T014 [P1] Source failure → `current.available = false`, no zeros.

Implementation:
- [x] T015 [P1] `reporting/domain`: `CurrentDepartmentUsage`, `QuotaState`.
- [x] T016 [P1] `reporting/application`: one read-only REPEATABLE READ transaction per section (current: quota and usage; historical: trips), calling `organization.api` and `booking.api`; a failure in one section leaves the other intact (test first). *Done 2026-12-12: trips and usage come from ports with no production source.*
- [x] T017 [P1] `reporting/adapter/web`: `GET /api/v1/department-usage` (current section), role check, Problem Details, OpenAPI annotations.
- [x] T018 [P1] Frontend `DepartmentUsage.tsx` in `ClientArea`: rows as in the spec's text mock, state as text + icon, configured quota note, empty and unavailable states; component test.
- [x] T019 [P1] Playwright `app/e2e/tests/department-usage.spec.ts` with axe and assertions on the text labels. *Done 2026-12-12: the figures are replaced in the browser.*

## Phase 2: Historical usage (AC2)

**Blocked by:** spec approval, T004, WW-87/WW-88 trips.

Tests first:
- [x] T020 [P] [P2] Unit tests: period conversion (November, DST days of 23 and 25 hours), validation (one bound, `from >= to`, > 1 year, future), clipping, trip counted in the period of its actual end, adjacent-period additivity, Recovered excluded.
- [ ] T021 [P] [P2] Cucumber scenario 5 (`@REQ_WW-24`).
- [ ] T022 [P] [P2] Integration test on the historical fixture: E6, E7, organization B's trips in the same period.

Implementation:
- [x] T023 [P2] `reporting/domain`: `Period`, `HistoricalDepartmentUsage`.
- [x] T024 [P2] Extend the endpoint with `from`/`to` and the `historical` section (422 on invalid input); `historical.available = false` on source failure.
- [x] T025 [P2] Frontend period selector (Last 7 days, Last 30 days, This month, Last month default, Custom), stated period, vehicle-hours and completed trips, "Recovered trips are not included" note.

## Polish

- [ ] T026 k6 SLO5 scenario in the WW-84 setup (target p95 < 800 ms, 25 users), with and without a period, under the shared SLO5 engineering task (PO request in PR #107) and WW-117's histogram. No cache before this measurement. *Open (2026-12-12): scenario written, nothing measured.*
- [x] T027 Handoff per `qa/handoff-contract.md`. Xray links stay "to be created by QA" until they exist; executions recorded only when they actually ran. *Done 2026-12-12: see handoff.md.*

## Order

Phase 0 can start now. Phase 1 after WW-22, WW-23, WW-30 (XD-20). Phase 2 after WW-87 and WW-88. Phase 1 does not depend on Phase 2. Intermediate PRs are allowed; the story is done only when all five ACs are verified.
