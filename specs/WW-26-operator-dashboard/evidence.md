# WW-26 evidence

Local results on 2026-12-07, branch `WW-26-operator-fleet-dashboard`, head `49269ec` (after merging the WW-116 head `de0866e`). This file is added in a later documentation-only commit. No secrets, no Xray results. Sections marked **pending** have not been done and carry no result.

## Automated results (local)
- `make verify` exit 0 at `49269ec`: `spotless:check`, Prettier and `tsc --noEmit`, Ruff, one `mvn verify` with **393 unit and 216 integration/Cucumber tests, 0 failures**, 60 frontend tests, simulator and scripts tests, strict MkDocs build. (An earlier run at `7712c4a`, before the merge of the WW-116 update: 380 unit and 216 integration, 60 frontend, exit 0.)
  - New suites inside that run: `FleetOverviewTest` 16, `ShortagePolicyTest` 18, `FleetDashboardServiceTest` 8, `TicketSummaryTest` 5, `ReportingArchitectureTest` 5, `DashboardApiIT` 19, `DashboardConcurrencyIT` 2, `DashboardActiveRuleIT` 1, `AcceptanceIT` 39 scenarios (31 before; 8 new in `features/reporting/fleet-dashboard.feature`), `dashboardFormat.test.ts` 13.
  - Existing suites unchanged and green, among them `ArchitectureTest`, `MaintenanceArchitectureTest`, `TicketServiceTest` 42, `TicketPolicyTest` 11, `OpenApiIT`.
- `make e2e` (run with `flock /tmp/ww-e2e.lock`) at `49269ec`: **77 of 77 passed**, including the 12 tests of `dashboard.spec.ts` (axe scan with no critical or serious violation, 375 px phone width, filters, shortage, ticket panel link, unavailable states, loading status, other roles) and the two new rows of the authorization matrix.
  - The first run at `7712c4a` failed 3 of 77 (74 passed): the dashboard overflowed a 375 px screen by 58 px, and two tests looked up the filter selects by an exact label. Fixed in `37befae` (W26-F-10 in `doc/content/qa/ai-log.md`).
- Negative control: changing the shortage rule from `available <= threshold` to `available < threshold` made `FleetOverviewTest` and `ShortagePolicyTest` fail (8 failures of 34); the rule was restored.
- Concurrency: `DashboardConcurrencyIT` opens 12 blocking tickets at once while 4 threads read the dashboard; every read counts each vehicle once and the final read shows 0 available and 12 in maintenance. A second, deterministic test shows a state change in an open transaction is not counted and is counted after the commit. Whether reads really interleaved with the writes is not forced (W26-F-01).

## After the independent review (W26-F-11 to W26-F-15), head `4b240a7`
- `make verify` exit 0 at `4b240a7`: **395 unit and 218 integration/Cucumber tests, 0 failures**, **62 frontend tests**. Changed or new suites: `FleetDashboardServiceTest` 10 (was 8), `DashboardConcurrencyIT` 3 (was 2), `DashboardSnapshotIT` 1 (new), `DashboardApiIT` 19, `AcceptanceIT` 39, `dashboardFormat.test.ts` 15 (was 13).
- The new `shortageSummary` vitest cases failed (2 of 15) before the wording change and passed after it.
- Negative control for W26-F-12: with `overview()` given no transaction (`TransactionOperations.withoutTransaction()`), `DashboardSnapshotIT` failed (1 failure: the vehicle allocated between the two reads was counted under "other organizations"); the configuration was restored and the test passes.
- `DashboardConcurrencyIT` now also swaps the states of two vehicles inside one transaction 60 times while 3 readers read; every read showed exactly 3 available, 3 in maintenance, 2 reserved, 2 in use.
- `make e2e` (run with `flock /tmp/ww-e2e.lock`) at `4b240a7`: **77 of 77 passed**, including the loading-status test with the always-mounted status element.

## Manual pass on 2026-12-08 at http://localhost:3020 (T014)
Done by Nuno (not by the agent), against a local isolated stack built from the head `2401d92` of this branch, with synthetic data seeded by the agent (organizations Acme Logistics, Beta Couriers, Gamma Labs; vehicles DASH-1 to DASH-6 in different states and allocations). Recorded from what he reported; nothing is inferred. The checks below were not itemised one by one.

| Persona | Check | Observed |
|---|---|---|
| ines.duarte (fleet manager) | Whole dashboard workflow (states, active flag, types, clients, filters, shortage, tickets, link to the ticket list) | "Every workflow is working." Not itemised per check. |
| ines.duarte | Ticket panel, "near deadline" count | One ticket was counted as near its deadline. Nuno checked it: it has 26 minutes left at the time of the pass, so he judged the count correct. |
| marta.oliveira, carlos.mendes, rui.tavares | `/app/fleet` shows Access denied | not reported; no result recorded |

Nuno also reported, for "every other page" as well as the technician page, that the expected account navigation and navbar look are missing, and that the top bar looks poor on a narrow screen (details in the WW-35 evidence). The top bar is shared by all stories and not specific to this one; it is not changed in this branch.

Second look on 2026-12-08 at http://localhost:3020: the stack was rebuilt from a temporary, never-committed copy of this branch's head plus the two commits of the navbar pull request (`637bb1e` account page and user menu, `7fa1cdc` phone layout), so the new bar could be seen next to the dashboard. Nuno reported "it works great". This shows the dashboard page next to the new bar only; it is not a test of this branch's own head, which still has the old bar until the navbar pull request is merged.

## Not done / for people
- Xray: the five atomic Tests exist (AT-US06-AC1 to AC5 = WW-154 to WW-158) and the scenarios carry their keys; the umbrella WW-41 stays linked to the story. No Xray result exists and none is claimed. Their Gherkin definitions omit the feature's Background step ("I am signed in as a fleet manager").
- Product Owner confirmation of decisions W26-D1 to W26-D12. Decided on 2026-12-09 (PR #107): W26-D4 (shortage is operational availability; the `available-requires-active` setting and `DashboardActiveRuleIT` were removed on 2026-12-10), W26-D9 (fleet-wide ticket panel, labelled) and XD-12 (retired vehicles). W26-D1 decided on 2026-12-10 (PR #107): the near-deadline count includes assigned and in-progress tickets; implemented on 2026-12-13 (see below).
- 2026-12-10, local after merging WW-116 and removing the setting: backend unit tests (`mvn test`) 385 passed, 0 failures. Integration, Cucumber and e2e were **not run** locally (no Docker access in that session); they run in CI on the PR head.
- SLO5 (dashboard p95 under 800 ms at 25 users) is not measured.
- `/api/v1/demo/fleet` is still served though no longer shown (W26-D8); removal is a separate clean-up.
- `doc/content/requirements/product-specification.md` (Appendix A, FR-O5 "partial") and `doc/content/architecture/components.md` were not changed; their owners decide.
- Independent review (coordinator) and human dispositions of W26-F-01 to W26-F-10; push, PR, merge and Jira transitions are for people.

## W26-D1 after the Product Owner decision (2026-12-13)

- Change: `TicketService.summary()` counts every unresolved ticket within the WW-116 time threshold; the ticket list still highlights only unassigned ones. The time rule is one private method, `isWithinDeadlineThreshold`, used by both.
- Local, on `40a86fd` plus this change: `TicketSummaryTest` 5/5, `TicketServiceTest` 44/44, `SlaPolicyTest` 15/15, `FleetDashboardServiceTest` 10/10; `DashboardApiIT` 19/19, `TicketApiIT` 35/35, `AcceptanceIT` 39/39 (feature AC4 now expects 2 more near-deadline tickets).
- Negative control: with the summary back on the old "unassigned only" rule, `TicketSummaryTest` fails 1 of 5 (expected 3). Code restored.
- Not run locally: the e2e suite (only the bound in `dashboard.spec.ts` changed: near deadline ≤ open, no longer ≤ unassigned); it runs in CI.

## Manual pass (T014), 2026-12-18

Nuno Costa did this pass himself, as `ines.duarte`. Claude Code wrote the step list beforehand, and Nuno marked each step with what he saw.
- **Stack:** a fresh local `ww-walk` stack built from `main` at `5c2103e8`, with synthetic data (100 vehicles, 3 organizations).
- **Viewports:** desktop browser, and 360 px in DevTools.

| Step | What was checked | Result |
|---|---|---|
| 1 | Counts by lifecycle state add up to the total (AC1) | pass |
| 2 | The active/inactive flag is shown apart from the states and adds up to the total (AC1) | pass |
| 3 | An "Unallocated" row appears without a filter (W26-D6) | pass |
| 4 | With a client filter, only that client's vehicles count and a note explains that unallocated vehicles are left out (AC2) | pass |
| 5 | Client and type filters together (AC2) | pass. **Observation:** "By type" still lists the other types with 0. Now WW-248 AC1 |
| 6 | A shortage is marked with text, not colour alone (AC3) | pass |
| 7 | The ticket panel counts tickets and links to the ticket list (AC4) | pass |
| 8 | Refresh | pass |
| 9 | No horizontal scroll at 360 px | pass. **Observation:** the vertical scroll is very long. Now WW-248 AC2 |
| 10 | Keyboard only | pass |
| 11 | `marta.oliveira` (employee) has no fleet area (AC6) | pass |

In the same session Nuno also found two layout defects outside this story's criteria:
- **WW-246:** the vehicle row actions wrap onto two lines.
- **WW-247:** in the allocation panel, the note overlaps the buttons.
