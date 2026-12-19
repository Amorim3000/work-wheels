# WW-116 evidence

Three kinds of evidence are kept apart, each with its own status. No secrets, no invented results. Sections marked **pending** have not been done yet and carry no result.

| Evidence | Status | Where |
|---|---|---|
| CI on the PR head | **done** for `de0866e` (CI run [47820914846](https://github.com/Amorim3000/work-wheels/actions/runs/47820914846), all jobs green including E2E) and for `8a84fe4` (run [47813222268](https://github.com/Amorim3000/work-wheels/actions/runs/47813222268), checked by the reviewer); **pending** for the head that removes the decision settings (2026-12-10) | the PR checks |
| Manual UI test **WW-145** (AT-US24-UI) | **done** on 2026-12-13 by the owner (Nuno Costa), all seven checks as expected; to be marked PASS in Xray by the owner in Test Execution WW-178 | section "Manual pass" below |
| Xray execution of WW-139 to WW-144 | **done** on 2026-12-13: the `Xray import` workflow (run [49173244235](https://github.com/Amorim3000/work-wheels/actions/runs/49173244235)) imported the Cucumber report of CI run [49160854152](https://github.com/Amorim3000/work-wheels/actions/runs/49160854152), the push to `main` at `ab9e9dc` that contains this story, into Test Execution [WW-178](https://work-wheels-tqs.atlassian.net/browse/WW-178); readback in Xray by the owner: WW-139 to WW-144 PASS (with WW-60 to WW-66 and WW-101 of WW-25, 14 Tests in all). Not yet in a Test Plan (G-02) | section "Not done / limits" |

The local results below are from 2026-12-06, before the settings were added and then removed.

## Automated results (local)
- 2026-12-11, decision E6 (one transaction per open, W116-F-26): `mvn verify` in `app/backend` exit 0 with **337 unit and 187 integration/Cucumber tests, 0 failures** (new: `TicketOpenLockIT`, three `TicketServiceTest` cases). `TicketOpenLockIT` was also run against the previous `TicketService` and failed (organization `null`), as expected. Frontend, e2e and docs were not re-run for this backend-only change.
- `make verify` exit 0: `spotless:check`, Prettier and `tsc --noEmit`, Ruff, one `mvn verify` with **341 unit and 186 integration/Cucumber tests, 0 failures**, 47 frontend tests, strict MkDocs build. (Earlier in the story: 328 and 186, 327 and 186, 322 and 186, 311 and 183, 288 and 177, then 281 and 176; the counts grew with the review fixes and decision D8.)
  - New or changed suites inside that run: `SlaPolicyTest` 15, `TicketTest` 47, `TicketServiceTest` 42, `FaultCategoriesTest` 24, `MaintenanceArchitectureTest` 5, `AuthentikPersonDirectoryTest` 6, `AuthentikClientTest` 9, `SystemFleetApiTest` 3, `TicketApiIT` 35, `TicketTenantIsolationIT` 10, `ProvisioningIT` 22, `AcceptanceIT` 31 scenarios, `FleetApiIT` (two new tests), `FlywayUpgradeIT` (counts 8 to 9 and 4 to 5, an expected consequence of V9).
  - `FaultCatalogTest` is unchanged and green.
- `make e2e`: 65 of 65 passed after the review fixes, decision D8 and the move of the tickets to their own section (on the way, `session.spec.ts` failed intermittently because the e2e `signOut` helper returned before the sign-out round trip finished; fixed in the helper, then 70 of 70 repeated runs of that spec), including the 13 ticket tests with the axe scan and the new rows of the authorization matrix. The escalation test, the load-failure tests (categories, technicians) and the Blocking-follows-category test (F-25) are new.
- Row-level security: `TicketTenantIsolationIT` runs as a non-superuser, non-bypass role with a two-organization fixture (ENABLE and FORCE checked, no context sees nothing, cross-organization read and write refused).
- Concurrency: `TicketApiIT` opens the same vehicle and category from 8 threads and gets one ticket. This found a real bug (an optimistic-lock conflict in `markUnderMaintenance` surfaced as a 500); fixed with a retry in `SystemFleetApi`, with a direct regression test in `FleetApiIT`.

## Manual pass (T016, Xray WW-145) - done 2026-12-13
Performed by the owner, Nuno Costa, in a browser on the isolated e2e stack (`make up ENV=e2e`, http://localhost:3100, synthetic inventory of 100 vehicles) built from `main` at `ab9e9dc`, the merge that contains this story. Recorded by the agent from what the owner reported ("OK for absolutely everything", using the inputs below); the agent did not see the screens. No screenshots were kept.

| Persona | Check | Observed |
|---|---|---|
| ines.duarte (fleet manager) | Fleet area has the section navigation Overview and Maintenance; Maintenance opens the tickets view; page lists unresolved tickets | as expected |
| ines.duarte | Open a blocking P1 Repair ticket for `bike-010`, category Brakes; ticket appears Open, time left under 4 h | as expected |
| ines.duarte | Submit `bike-010` and Brakes again; one ticket remains, message shown | as expected |
| ines.duarte | Blank description shows an error and creates nothing | as expected |
| ines.duarte | Assign a technician to the `bike-010` ticket; row shows Assigned and the assignee | as expected |
| marta.oliveira (employee) | No link to the tickets; `/app/fleet/tickets` shows Access denied | as expected |
| carlos.mendes (technician) | No link to the tickets; `/app/fleet/tickets` shows Access denied | as expected |

## Not done / limits
- Xray: the atomic Tests AT-US24-AC1 to AC6 are WW-139 to WW-144 (keys read from Jira by the owner) and the scenarios carry them; the manual UI Test AT-US24-UI is WW-145, and a duplicate import (WW-133 to WW-138) is for the owner to delete. Not verified by the agent: that the six are of type Cucumber. The Xray result of WW-139 to WW-144 is Test Execution WW-178 (2026-12-13, see the table above); WW-145 is manual: performed on 2026-12-13 (section "Manual pass"), marked in Xray by the owner. Only the Cucumber scenarios report to Xray; JUnit and Playwright tests are not imported.
- D1 (near deadline is 25% of the SLA window) is confirmed by the owner. D8 was approved by the Product Owner on 2026-12-07; D2, D8 and F-23 were confirmed as the only behaviour on 2026-12-09, and their settings were removed on 2026-12-10 (`TicketDecisionsTest` pins them). The SLA is global for the MVP and a ticket's organization is historical (spec, Decisions).
- Technician names: the picker shows the display name read from Authentik by `AuthentikPersonDirectory` (best effort; the subject is shown when the name cannot be read). Not covered by an automated test against a real Authentik; the unit test uses a local HTTP server and the integration tests a fake directory.
- Repair categories come from `GET /api/v1/tickets/categories` (telemetry catalogue); only the wording of a key is kept in the UI, with a readable fallback for a new key.
- `MaintenanceApi` exposes only `hasUnresolvedBlockingTicket`; `openTicket` is added when WW-28 or WW-32 needs it.
- The branch includes the temporary dompurify commit (PR #82) and adds the dev dependency `@axe-core/playwright` in `app/e2e`; both are called out in the PR.
- Each of the 19 commits of the first push was checked on its own for backend compile and unit tests, TypeScript and the frontend tests (all green, run in a separate worktree). Integration tests and e2e were run only on the head, not per commit.
- The new dev dependency `@axe-core/playwright` has `npm audit` 0 vulnerabilities (all dependencies of `app/e2e`); Trivy itself is not installed here and runs in CI.
- Independent AI review: first review 9 findings (F-01 to F-09); human review of PR #84 (repository owner, Claude Code Opus 5.5 assisted) accepted F-02, F-03 and F-06 and added F-10; a read-only Opus 5.5 review of the corrected branch added F-11 to F-16 a second Opus 5.5 pass added F-17 to F-20 and a third F-21 to F-24 (no important defect in the third). All 25 have a code, test or documentation answer (section 10 of `doc/content/qa/ai-log.md`). D8 was chosen by the agent under the owner's "pick whatever you see most fit" and approved by the Product Owner on 2026-12-07. The human dispositions of the reviewer (2026-12-07) are recorded in `ai-log.md` section 10; F-01, F-04, F-05 and F-07 to F-09 still have none. F-26 (BR18 when the vehicle update fails and nobody retries) is open, for the WW-30 contract.

## Manual pass (T016), 2026-12-18

Nuno Costa carried out this pass himself, on the same `ww-walk` stack as the WW-26 pass: `main` at `5c2103e8`, with synthetic data. Claude Code wrote the list of steps; Nuno marked each one with what he saw.

**As `ines.duarte`:**

| Step | Check | Result |
|---|---|---|
| 1 | A Brakes repair ticket comes with Blocking pre-checked and a deadline of 4 h for P1 (US1.1, W116-F-23) | pass |
| 2 | The vehicle of the blocking ticket goes to Maintenance (US1.2) | pass |
| 3 | A cosmetic, non-blocking ticket leaves its vehicle Available (US1.3) | pass |
| 4 | The same vehicle with the same category returns the existing ticket; no second ticket is created (US1.4) | pass |
| 5 | A double click creates one ticket (W116-F-22) | pass |
| 6 | The list is ordered by priority, then deadline, and shows the time left (US3.1) | pass |
| 7 | An unassigned ticket near its deadline is highlighted (US3.2) | **not verified by hand.** No ticket was near its deadline during the session. Covered by `TicketApiIT` and the e2e suite |
| 8 | Assigning a ticket to `carlos.mendes` shows it as Assigned with his name (US2.1, W116-F-14) | pass |
| 9 | Repeating the same assignment gives the same result, with no error (US2.2) | pass |
| 10 | The technician picker lists only operator technicians (W116-F-02/F-11) | pass |
| 11 | The ticket vehicle picker does not offer retired vehicles (W116-F-07) | pass. Nuno also checked that a retired vehicle whose removal was confirmed stays in the vehicle list as Retired and Inactive, with no organization or hub (XD-12, as designed) |
| 12 | At 360 px, tickets are shown as cards with no horizontal scroll (WW-243) | pass |

**As `carlos.mendes`:**

| Step | Check | Result |
|---|---|---|
| 13 | The technician's list (WW-34) | pass |
| 14 | The detail panel's focus handling | pass |
| 15 | Start work, then Resolve (WW-35) | pass |
| 16 | The technician cannot open or assign tickets (US4.1) | pass |

**As `marta.oliveira`:**

| Step | Check | Result |
|---|---|---|
| 17 | The employee has no access to the ticket list (US4.1) | pass |
