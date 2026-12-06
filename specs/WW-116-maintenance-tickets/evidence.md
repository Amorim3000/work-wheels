# WW-116 evidence

Local results on 2026-12-06. Exact-head CI evidence is attached to the PR. No secrets, no Xray results. Sections marked **pending** have not been done yet and carry no result.

## Automated results (local)
- `make verify` exit 0: `spotless:check`, Prettier and `tsc --noEmit`, Ruff, one `mvn verify` with **288 unit and 177 integration/Cucumber tests (after the review fixes; 281 and 176 before), 0 failures**, 28 frontend tests, strict MkDocs build.
  - New or changed suites inside that run: `SlaPolicyTest` 15, `TicketTest` 37, `TicketServiceTest` 24, `FaultCategoriesTest` 21, `MaintenanceArchitectureTest` 5, `TicketApiIT` 28, `TicketTenantIsolationIT` 10, `AcceptanceIT` 30 scenarios, `FleetApiIT` (two new tests), `FlywayUpgradeIT` (counts 8 to 9 and 4 to 5, an expected consequence of V9).
  - `FaultCatalogTest` is unchanged and green.
- `make e2e`: 61 of 61 passed after the review fixes and the move of the tickets to their own section (on the way, `session.spec.ts` failed intermittently because the e2e `signOut` helper returned before the sign-out round trip finished; fixed in the helper, then 61 of 61 and 70 of 70 repeated runs of that spec), including the 9 new ticket tests with the axe scan and the new rows of the authorization matrix.
- Row-level security: `TicketTenantIsolationIT` runs as a non-superuser, non-bypass role with a two-organization fixture (ENABLE and FORCE checked, no context sees nothing, cross-organization read and write refused).
- Concurrency: `TicketApiIT` opens the same vehicle and category from 8 threads and gets one ticket. This found a real bug (an optimistic-lock conflict in `markUnderMaintenance` surfaced as a 500); fixed with a retry in `SystemFleetApi`, with a direct regression test in `FleetApiIT`.

## Manual pass at http://localhost:3000 (T016) - pending
Not done by the agent. To be recorded from what the person actually saw.

| Persona | Check | Observed |
|---|---|---|
| ines.duarte (fleet manager) | Fleet area has the section navigation Overview and Maintenance; Maintenance opens the tickets view; page lists unresolved tickets (loading and empty states) | pending |
| ines.duarte | Open a blocking P1 Repair ticket for a vehicle; ticket appears Open, time left under 4 h | pending |
| ines.duarte | Submit the same vehicle and category again; one ticket remains, message shown | pending |
| ines.duarte | Blank description shows an error and creates nothing | pending |
| ines.duarte | Assign a technician; row shows Assigned and the assignee | pending |
| marta.oliveira (employee) | `/app/fleet/tickets` shows Access denied, no link | pending |
| carlos.mendes (technician) | `/app/fleet/tickets` shows Access denied, no link | pending |

## Not done / limits
- Xray: the atomic Tests AT-US24-AC1 to AC6 are WW-139 to WW-144 (keys read from Jira by the owner) and the scenarios carry them; the manual UI Test AT-US24-UI has no key yet, and a duplicate import (WW-133 to WW-138) is for the owner to delete. Not verified by the agent: that the six are of type Cucumber. No Xray result exists and none is claimed. Only the Cucumber scenarios report to Xray; JUnit and Playwright tests are not imported.
- D1 (near deadline is 25% of the SLA window) and D2 (a blocking ticket on a vehicle in use does not interrupt the trip) are recorded decisions awaiting Product Owner confirmation.
- The technician picker shows the department and subject, not a display name, because names live in Authentik; a follow-up is needed.
- The repair category options in the UI are a static list of catalogue keys; an endpoint would remove the copy.
- `MaintenanceApi` exposes only `hasUnresolvedBlockingTicket`; `openTicket` is added when WW-28 or WW-32 needs it.
- The branch includes the temporary dompurify commit (PR #82) and adds the dev dependency `@axe-core/playwright` in `app/e2e`; both are called out in the PR.
- The 10 commits were checked together (`make verify`, `make e2e`), not one by one.
- Independent AI review: done, 9 findings, section 10 of `doc/content/qa/ai-log.md`. Fixed: 5 (guarded maintenance move, lost-race 409, fail-fast fraction, null fault code, retired vehicles in the picker) plus the contract table. Open: the duplicate-request question (needs the Product Owner), the UI duplicate message, and technician filtering by organization. Dispositions are pending.
