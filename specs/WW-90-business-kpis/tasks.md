# Tasks: WW-90 — Business KPIs for client managers

**Input:** [spec](spec.md), [plan](plan.md), [test design](test-design/README.md). A task is ticked only with real evidence.

## Phase 0 — Agreement
- [x] T001 Spec, plan and test design drafted from the Jira text read on 2026-12-18 (Claude Code at Nuno's request).
- [ ] T002 [HUMAN] Split the umbrella Xray Test WW-97 (KPI part) into one Test per criterion and add the keys to this spec.
- [ ] T003 [HUMAN, PO] Answer Q-01, Q-02, Q-03 and Q-05 ([review-questions.md](review-questions.md)).
- [ ] T004 [HUMAN] Someone other than the implementer checks the fixture's expected values by hand (D16).
- [ ] T005 [HUMAN] Reviewer approves spec and plan.

## Phase 1 — Implementation (after Phase 0)
- [ ] T006 Domain `BusinessKpis` and `VehicleTimeline` with the fixture and edge-case unit tests, jqwik properties.
- [ ] T007 `maintenance.api.RepairTimes` and its JDBC adapter; IT under RLS.
- [ ] T008 Availability target (per Q-03), migration if needed.
- [ ] T009 `BusinessKpiQuery`, controller, security rule, OpenAPI; IT with the fixture, tenant isolation and source failure.
- [ ] T010 Cucumber feature, one scenario per criterion.
- [ ] T011 Page in the client manager area; vitest, Playwright and axe.
- [ ] T012 k6 SLO5 scenario (with WW-84).

## Phase 2 — After trips (WW-87/88)
- [ ] T013 Utilization and uses per day become available; consistency test history vs trip records (Q-02).
