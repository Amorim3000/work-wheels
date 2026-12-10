# WW-35 evidence

Measured on 2026-12-07 on branch `WW-35-update-and-resolve-maintenance-tickets` (stacked on `WW-34-Technician-ticket-list`, merged at `004bfeb`). No Xray result exists and none is claimed; the atomic Xray Tests of the criteria exist (AT-US15-AC1 to AC5 = WW-159 to WW-163) and the scenarios carry their keys; the umbrella WW-50 stays linked to the story.

- `make verify` exit 0 (run after the last code change; only e2e test files and documents changed afterwards, and the final run at the head is recorded below): `spotless:check`, Prettier, `tsc --noEmit`, Ruff, one `mvn verify` with **419 unit and 240 integration/Cucumber tests, 0 failures**, 67 frontend tests, strict MkDocs build.
- `make e2e` (run as `flock /tmp/ww-e2e.lock make e2e`): **76 of 76 passed**, including 5 new tests in `ticket-resolution.spec.ts` at 390 x 844 (start and resolve with the vehicle released and the history, two blockers, stale screen, route refusals, axe scan with no critical or serious violation) and the new authorization test of the three routes. The first run had 2 failures, both wrong expectations in the new tests, not defects: a newly registered vehicle is inactive (ADR 0013), so the screen correctly says "available again but inactive", and a stale screen is answered `TICKET_VERSION_CONFLICT` because the version is checked before the transition (as specified). The tests were corrected; the second run passed.
- New automated tests: `TicketTransitionTest` (18), `TicketWorkServiceTest` (27 at the time, both values of W35-D3 and W35-D6; on 2026-12-10 the alternatives were removed and the IN_USE recheck regression test added, see below), `VehicleTest` (+2 parameterised, 7 cases), `SystemFleetApiTest` (+1), `MaintenancePropertiesTest` (+1), `FleetApiIT` (+2), `TicketResolutionApiIT` (14), `TicketEventTenantIsolationIT` (5), `FlywayUpgradeIT` (+1, the V10 back-fill), Cucumber `ticket-resolution.feature` (8 scenarios), vitest (+8).
- The concurrency test `TicketResolutionApiIT.w35D8...` was checked against a mutation: with the advisory lock statement disabled locally it failed in round 0 (vehicle AVAILABLE with an unresolved blocking ticket); with the lock it passes. The mutation was reverted and never committed.
- `FlywayUpgradeIT` pins the number of migrations; it now expects V10 (10 on a clean database, V5 to V10 on the upgrade path). This follows the new migration; no assertion was removed.

## Independent review round (2026-12-07)
Findings M1, M2, M3 and L1 to L8 of the independent Opus review are W35-F-10 to W35-F-20 in `doc/content/qa/ai-log.md`. All are pending; none is approved. Commits: `fb48962`, `c7ab289`, `421f79d`, `7a469a7` and this evidence commit.

- `make verify` exit 0 at `7a469a7` (the last commit before this evidence file; this commit changes only this file): `spotless:check`, Prettier, `tsc --noEmit`, Ruff, one `mvn verify` with **430 unit and 245 integration/Cucumber tests, 0 failures**, 70 frontend tests, strict MkDocs build. The `ERROR` lines in its log are expected output of tests that provoke failures (the V5 collision migration, duplicate identifiers).
- `flock /tmp/ww-e2e.lock make e2e` at `421f79d` (the last code commit; later commits change only documents): **76 of 76 passed**, including the new focus assertions in `ticket-resolution.spec.ts`.
- New or changed tests: `FlywayUpgradeIT` (+1: upgrade as a `NOSUPERUSER NOBYPASSRLS` owner), `TicketWorkServiceTest` (+6: `RELEASE_UNCERTAIN` after a fleet or a telemetry failure, the fault re-check on a repeat, the outcome of a repeated resolve; one assertion changed from `release` null to the derived `RELEASED`, as review L7 asked), `TicketEventTenantIsolationIT` (+1: order by version), `TicketResolutionApiIT` (+3: negative version, outcome of a retried resolve, rollback when the release fails), `ArchitectureTest` (+5 rules), vitest (+3), Playwright (focus assertions in two existing tests).
- Mutation checks, reverted and never committed: without the `set_config` line in V10 the non-superuser upgrade test failed; with the work of `withVehicleLock` run outside the transaction the rollback test failed; with the old order (`occurred_at`, then version) the order test failed.
- Not as asked: a negative version answers **422** `VALIDATION_FAILED`, not 400, because the project answers every validation error with 422 (`TicketExceptionHandler`). M3 (telemetry window) is documented, not fixed: the fix changes the telemetry module.

## Manual pass on 2026-12-08 at http://localhost:3010
Done by Nuno (not by the agent), against a local isolated stack built from the head `b706591` of this branch, so it contains the WW-116 and WW-34 work this branch is stacked on. Recorded from what he reported; nothing here is inferred. The screen was a narrow, phone-width view of about 330 px (screenshot of the technician's Field service page); the device was not recorded, so this is not claimed as a real phone.

| Area | Observed |
|---|---|
| Workflows (open and assign tickets, technician list, start and resolve) | "Every workflow is working." Not itemised per step. |
| Field service page as carlos.mendes on a narrow screen | The top bar looks poor: "Work Wheels", the "Field service" link, the user name and the "Sign out" button wrap onto several lines and look crowded. |
| Navigation and account | The account navigation and the updated navbar look that Nuno expected are not on this page or on the other pages. The page shows the original top bar; the account details are a panel under each page. |
| Starting work | Nuno found it unintuitive that "Details" must be opened before "Start work" can be used; he expected the start action on the ticket in the list. |

What the agent found when checking these (code and git history, 2026-12-08):
- The navbar and account page Nuno expected exist only in commit `8bf1658` on the local branch `chore/ui-navbar-and-account-page`. That branch was never pushed, has no pull request and is not part of WW-116, WW-34, WW-35 or WW-26, so no running stack can show it.
- "Start work" is in the detail panel as specified (FR-006 in `spec.md`); the list row has only "Details". Moving it to the list is a change of the specification, not a defect a test found.

Follow-up on the Start work observation (2026-12-08, requested by Nuno): "Start work" is now also on the ticket card for an assigned ticket (`MyTickets.tsx`, no API change: the list already carries the version). Resolve stays in the details. FR-006 in `spec.md` is updated.
- `make verify` exit 0 with the change: 245 integration/Cucumber tests, 0 failures, 70 frontend tests.
- `flock /tmp/ww-e2e.lock make e2e`: **78 of 78 passed**, including 2 new tests in `ticket-resolution.spec.ts` (start from the card: the card stays, shows In progress, the history records the technician; start from a stale list: refused above the list with focus on the message, the list reloads, the history is unchanged).
- Second look by Nuno on 2026-12-08 at http://localhost:3010 (stack rebuilt from the head of `chore/ui-navbar-and-account-page`, which includes this branch): he saw "Start work" twice when a ticket's details were open and asked for one; fixed in `b60bcb2` (the card's button is hidden while its details are open; e2e asserts exactly one; `make verify` exit 0, e2e 78 of 78). After that fix he reported "Ok good", i.e. no further problem; the top bar, user menu, account page and the Start button were part of what he looked at, but he did not itemise them.

The navbar and account-page observations are not part of this branch; they are handled on `chore/ui-navbar-and-account-page` (separate pull request).

## Not done / for people
- Dispositions of the self-review (W35-F-01 to W35-F-09) and of the independent review (W35-F-10 to W35-F-20) in `doc/content/qa/ai-log.md`, all pending.
- Product Owner: the accepted telemetry risk (W35-D8, `product-decisions.md`) and the data-erasure limit of the append-only history (spec edge cases).
- Xray: the five atomic Tests exist (AT-US15-AC1 to AC5 = WW-159 to WW-163) and the scenarios carry their keys. No Xray execution result exists and none is claimed.
- Product Owner confirmation of decisions W35-D1 to W35-D11 (spec.md), in particular W35-D7 (battery is not a release condition, US15 AC7 vs BR18) and W35-D10 (who releases a vehicle kept by a fault).
- A manual pass on a real phone has not been done (the pass above used a narrow screen, device not recorded). The navbar observations are handled in a separate branch and need to be looked at again. Jira status, PR, review and merge are for people.

## Changes of 2026-12-10 (PO decisions on PR #106 and review of PR #106)
- `resolve-from-assigned` and `release-fault-reading` (`FRESH_ONLY`) are removed; `TicketWorkPolicy` is gone. `TicketWorkServiceTest` and `TicketTransitionTest` pin the decided behaviour (an assigned ticket must be started; a reading just older than the staleness limit with a blocking fault still keeps the vehicle).
- The post-commit fault recheck used `markUnderMaintenance`, which could put a vehicle whose trip had started since the release into maintenance (against WW-107 D-04). It now uses `markUnderMaintenanceUnlessInUse`. New test `w35D8TheRecheckAfterTheCommitDoesNotInterruptATripThatStartedSinceTheRelease`; negative control: with the old call the test fails (run locally on 2026-12-10).
- Local: backend unit tests (`mvn test`) 420 passed, 0 failures, on the WW-35 branch after merging WW-34 and WW-116. Integration, Cucumber and e2e were **not run** locally (no Docker access in that session); they run in CI on the PR head.
