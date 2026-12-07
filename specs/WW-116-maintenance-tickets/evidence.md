# WW-116 evidence

Local results on 2026-12-06. Exact-head CI evidence is attached to the PR. No secrets, no Xray results. Sections marked **pending** have not been done yet and carry no result.

## Automated results (local)
- `make verify` exit 0: `spotless:check`, Prettier and `tsc --noEmit`, Ruff, one `mvn verify` with **311 unit and 183 integration/Cucumber tests, 0 failures**, 33 frontend tests, strict MkDocs build. (Earlier in the story: 288 and 177, then 281 and 176; the counts grew with the review fixes and decision D8.)
  - New or changed suites inside that run: `SlaPolicyTest` 15, `TicketTest` 47, `TicketServiceTest` 35, `FaultCategoriesTest` 24, `MaintenanceArchitectureTest` 5, `AuthentikPersonDirectoryTest` 3, `AuthentikClientTest` 8, `TicketApiIT` 32, `TicketTenantIsolationIT` 10, `ProvisioningIT` 22, `AcceptanceIT` 31 scenarios, `FleetApiIT` (two new tests), `FlywayUpgradeIT` (counts 8 to 9 and 4 to 5, an expected consequence of V9).
  - `FaultCatalogTest` is unchanged and green.
- `make e2e`: 62 of 62 passed after the review fixes, decision D8 and the move of the tickets to their own section (on the way, `session.spec.ts` failed intermittently because the e2e `signOut` helper returned before the sign-out round trip finished; fixed in the helper, then 70 of 70 repeated runs of that spec), including the 10 new ticket tests with the axe scan and the new rows of the authorization matrix. The escalation e2e test is the tenth ticket test.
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
- D1 (near deadline is 25% of the SLA window) is confirmed by the owner. D2 (a blocking ticket on a vehicle in use does not interrupt the trip) and D8 (a stricter repeated request raises the existing ticket) await Product Owner confirmation.
- Technician names: the picker shows the display name read from Authentik by `AuthentikPersonDirectory` (best effort; the subject is shown when the name cannot be read). Not covered by an automated test against a real Authentik; the unit test uses a local HTTP server and the integration tests a fake directory.
- Repair categories come from `GET /api/v1/tickets/categories` (telemetry catalogue); only the wording of a key is kept in the UI, with a readable fallback for a new key.
- `MaintenanceApi` exposes only `hasUnresolvedBlockingTicket`; `openTicket` is added when WW-28 or WW-32 needs it.
- The branch includes the temporary dompurify commit (PR #82) and adds the dev dependency `@axe-core/playwright` in `app/e2e`; both are called out in the PR.
- Each of the 19 commits of the first push was checked on its own for backend compile and unit tests, TypeScript and the frontend tests (all green, run in a separate worktree). Integration tests and e2e were run only on the head, not per commit.
- The new dev dependency `@axe-core/playwright` has `npm audit` 0 vulnerabilities (all dependencies of `app/e2e`); Trivy itself is not installed here and runs in CI.
- Independent AI review: done, 9 findings, section 10 of `doc/content/qa/ai-log.md`. Fixed: 5 (guarded maintenance move, lost-race 409, fail-fast fraction, null fault code, retired vehicles in the picker) plus the contract table. All findings now have a code or documentation answer (F-02, F-03 and F-06 after the first review, see `ai-log.md`); the owner chose the D8 option. Dispositions are pending.
