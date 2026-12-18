# Tasks: WW-26 — Fleet operator dashboard

**Input:** [spec](spec.md), [plan](plan.md). `[P]` = parallelisable. A task is ticked only with real evidence ([evidence.md](evidence.md)). Decisions W26-D1 to W26-D12 were chosen by the agent under the owner's delegation; the Product Owner has not confirmed them.

## Phase 0 — Agreement
- [x] T001 Spec written from the Jira text pasted by the owner on 2026-12-07 (five criteria), with decisions W26-D1 to W26-D12, each in one property or one named function.
- [x] T002 [HUMAN + draft] Split the umbrella Xray Test WW-41 into one Test per criterion. The agent drafted the import file (five Cucumber Tests, AT-US06-AC1 to AC5, requirement WW-26); the owner imports it, gives the keys, and the scenarios' `@TEST_WW-41` tags are then replaced by the key of their `@ACn` criterion.
- [ ] T003 Reviewer approves spec and plan; Product Owner confirms or changes the decisions (in particular W26-D4, W26-D9).

## Phase 1 — Tests first
- [x] T004 [P] Unit tests: `FleetOverviewTest` (fixture with every state), `ShortagePolicyTest`, `FleetDashboardServiceTest`, `TicketSummaryTest`, `ReportingArchitectureTest`.
- [x] T005 [P] Integration tests: `DashboardApiIT` (every state, two clients, unallocated, filters, shortage, ticket counts, role matrix incl. HEAD, filter errors), `DashboardConcurrencyIT` (concurrent changes; states swapped in transactions; uncommitted change not counted), `DashboardSnapshotIT` (one snapshot for the whole answer), `DashboardActiveRuleIT` (W26-D4 flipped by configuration).
- [x] T006 [P] Cucumber `features/reporting/fleet-dashboard.feature` (`@REQ_WW-26`, every scenario `@TEST_WW-154` to `@TEST_WW-158` and `@ACn`) with `DashboardSteps`.

## Phase 2 — Backend
- [x] T007 `fleet.api.FleetInventoryQuery` (one JPQL projection, caller's tenant scope), `maintenance.api.TicketSummaryQuery` (shares the near-deadline function with the WW-116 list), `organization.api.ClientDirectory`.
- [x] T008 `reporting` module: domain `FleetOverview`, `ShortagePolicy`; `FleetDashboardService`; `FleetDashboardController`, `DashboardExceptionHandler`; `ReportingProperties`.
- [x] T009 Routes in `SecurityConfiguration.routes()` (GET and HEAD, fleet manager).

## Phase 3 — Frontend and e2e
- [x] T010 [P] `dashboardFormat.ts` with `dashboardFormat.test.ts`.
- [x] T011 `Dashboard.tsx` in the Fleet Overview, replacing the demonstration panel; styles appended with existing tokens.
- [x] T012 Playwright `dashboard.spec.ts` (axe, phone width, filters, shortage, ticket link, unavailable states, other roles) and the two rows of the authorization matrix.

## Phase 4 — Validation and handoff
- [x] T013 `make verify` and `make e2e` at the head (results in [evidence.md](evidence.md)).
- [x] T014 Manual pass at http://localhost:3000 as `ines.duarte` (person). *(Done by Nuno Costa on 2026-12-18; results in `evidence.md`.)*
- [ ] T015 Independent review (coordinator: done, 5 low findings W26-F-11 to F-15, all fixed) and human dispositions of the findings in `doc/content/qa/ai-log.md` section 11. *(Checked 2026-12-18: review done; human dispositions still pending.)*
- [x] T016 [HUMAN] Push, PR, review, merge, Xray import, Jira transitions. Agents do none of these. *(Checked 2026-12-18: #107 approved by Francisco and merged on 15 Dec, then #157; Tests WW-154 to WW-158; imported with `main` in WW-245; Jira set to Concluído by Nuno on 18 Dec.)*
