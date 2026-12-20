# Tasks: WW-90 — Business KPIs for client managers

**Input:** [spec](spec.md), [plan](plan.md), [test design](test-design/README.md). A task is ticked only with real evidence.

## Phase 0 — Agreement
- [x] T001 Spec, plan and test design drafted from the Jira text read on 2026-12-18 (Claude Code at Nuno's request).
- [x] T002 [HUMAN] Split the umbrella Xray Test WW-97 (KPI part) into one Test per criterion and add the keys to this spec. Done 19 Dec at Nuno's request: WW-274 (AC1) to WW-279 (AC6), linked to WW-90.
- [x] T003 [HUMAN, PO] Answer Q-01, Q-02, Q-03 and Q-05 ([review-questions.md](review-questions.md)). Answered by Afonso on 19 Dec (#175); new Q-06 open (who edits the target).
- [x] T004 [HUMAN] Someone other than the implementer checks the fixture's expected values by hand (D16). Afonso checked the fixture's arithmetic (#175, 19 Dec) and approved it by direct message to Nuno on 20 Dec 2026 (reported by Nuno; to be confirmed with his GitHub Approve, which the ruleset requires).
- [x] T005 [HUMAN] Reviewer approves spec and plan. Approved by Afonso by direct message to Nuno on 20 Dec 2026 (reported by Nuno; to be confirmed with his GitHub Approve, which the ruleset requires).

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
- T013: `BusinessKpiTripConsistencyIT` (real trips vs history). T004 and T005: approved by Afonso by message on 20 Dec (see above). T012 (k6) stays open.
