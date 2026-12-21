# Tasks: WW-90 — Business KPIs for client managers

**Input:** [spec](spec.md), [plan](plan.md), [test design](test-design/README.md). A task is ticked only with real evidence.

## Phase 0 — Agreement
- [x] T001 Spec, plan and test design drafted from the Jira text read on 2026-12-18 (Claude Code at Nuno's request).
- [x] T002 [HUMAN] Split the umbrella Xray Test WW-97 (KPI part) into one Test per criterion and add the keys to this spec. Done 19 Dec at Nuno's request: WW-274 (AC1) to WW-279 (AC6), linked to WW-90.
- [x] T003 [HUMAN, PO] Answer Q-01, Q-02, Q-03 and Q-05 ([review-questions.md](review-questions.md)). Answered by Afonso on 19 Dec (#175); new Q-06 open (who edits the target).
- [ ] T004 [HUMAN] Someone other than the implementer checks the fixture's expected values by hand (D16). Afonso's AI-assisted review of 20 Dec (#179) recomputed the four oracles (Org A: 5/72 = 0.0694; 66/72 = 0.9167; 3/(72/24) = 1; MTTR 43/3 = 14.3 h) and they match, but he wrote that this does not replace the human D16 check, which stays open.
- [ ] T005 [HUMAN] Reviewer approves spec and plan. Afonso's review of 20 Dec (#179, changes requested): formal approval after the review's corrections, aligned with #175.

## Phase 1 — Implementation (after Phase 0)
- [x] T006 Domain `BusinessKpis` and `VehicleTimeline` with the fixture and edge-case unit tests, jqwik properties.
- [x] T007 `maintenance.api.RepairTimes` and its JDBC adapter; IT under RLS.
- [x] T008 Availability target (per Q-03), migration if needed.
- [x] T009 `BusinessKpiQuery`, controller, security rule, OpenAPI; IT with the fixture, tenant isolation and source failure.
- [x] T010 Cucumber feature, one scenario per criterion.
- [x] T011 Page in the client manager area; vitest, Playwright and axe.
- [ ] T012 k6 SLO5 scenario (with WW-84).

## Phase 2 — After trips (WW-87/88)
- [x] T013 Utilization and uses per day become available; consistency test history vs trip records (Q-02).

## Notes on the ticked tasks (19 Dec 2026, draft PR, before formal approval of spec and plan)
- T006: `BusinessKpis`, `VehicleTime` (the plan's `VehicleTimeline`), oracle and edge-case tests, one jqwik property (fractions in [0, 1]).
- T007: `maintenance.api.RepairTimes` + `JdbcRepairTimes`; checked under RLS in `BusinessKpiApiIT`.
- T008: Q-03 option A: `use_rules.availability_target_percent` (V28, default 90) read through `organization.api.AvailabilityTargets`. Q-06 (PO, 20 Dec) is done:
  - the operator edits the target (FR-008);
  - tests: `AvailabilityTargetIT` 11/11, with a negative control on the two-decimal rule; vitest for `availabilityTarget.test.ts`; the Playwright test `availability-target.spec.ts`, with axe.
- T009: no OpenAPI file change beyond the controller annotations.
- T011: vitest and Playwright written; the Playwright run result is in the handoff.
- T013: `BusinessKpiTripConsistencyIT` (real trips vs history). T004 and T005 stay open (Afonso's review of 20 Dec). T012 (k6) is a follow-up.

## Review of 20 Dec (Afonso, #179, changes requested)
- [x] R1 `BusinessKpiQuery` measures up to min(to, asOf), so future time never enters a denominator; `BusinessKpiQueryTest.aPeriodEndingInTheFutureCountsOnlyUpToNow` (6 h / 10 h; negative control: without the limit it reads 20 h / 24 h and fails).
- [x] R2 Q-04: the longest period is 366 days, not one calendar year (`UsagePeriod.of(..., 366)`; WW-24 keeps one year); `theLongestPeriodIs366Days`.
- [x] R3 `trips-recorded-since`: unset, it is the instant the trip-table migration (V24) ran in this deployment's database, never earlier than the first trip; a configured value overrides it and should only be later. `TripsRecordedSinceIT`.
- [x] R4 W90-F-02 confirmed by the PO: "no active time" takes precedence.
- Follow-ups (PO: not blocking): an audit of target changes, rounding, k6 (T012).

