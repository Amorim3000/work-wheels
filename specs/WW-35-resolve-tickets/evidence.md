# WW-35 evidence

Measured on 2026-12-07 on branch `WW-35-update-and-resolve-maintenance-tickets` (stacked on `WW-34-Technician-ticket-list`, merged at `004bfeb`). No Xray result exists and none is claimed; the atomic Xray Tests of the criteria are not created yet (scenarios carry the umbrella `@TEST_WW-50`).

- `make verify` exit 0 (run after the last code change; only e2e test files and documents changed afterwards, and the final run at the head is recorded below): `spotless:check`, Prettier, `tsc --noEmit`, Ruff, one `mvn verify` with **419 unit and 240 integration/Cucumber tests, 0 failures**, 67 frontend tests, strict MkDocs build.
- `make e2e` (run as `flock /tmp/ww-e2e.lock make e2e`): **76 of 76 passed**, including 5 new tests in `ticket-resolution.spec.ts` at 390 x 844 (start and resolve with the vehicle released and the history, two blockers, stale screen, route refusals, axe scan with no critical or serious violation) and the new authorization test of the three routes. The first run had 2 failures, both wrong expectations in the new tests, not defects: a newly registered vehicle is inactive (ADR 0013), so the screen correctly says "available again but inactive", and a stale screen is answered `TICKET_VERSION_CONFLICT` because the version is checked before the transition (as specified). The tests were corrected; the second run passed.
- New automated tests: `TicketTransitionTest` (18), `TicketWorkServiceTest` (27, both values of W35-D3 and W35-D6), `VehicleTest` (+2 parameterised, 7 cases), `SystemFleetApiTest` (+1), `MaintenancePropertiesTest` (+1), `FleetApiIT` (+2), `TicketResolutionApiIT` (14), `TicketEventTenantIsolationIT` (5), `FlywayUpgradeIT` (+1, the V10 back-fill), Cucumber `ticket-resolution.feature` (8 scenarios), vitest (+8).
- The concurrency test `TicketResolutionApiIT.w35D8...` was checked against a mutation: with the advisory lock statement disabled locally it failed in round 0 (vehicle AVAILABLE with an unresolved blocking ticket); with the lock it passes. The mutation was reverted and never committed.
- `FlywayUpgradeIT` pins the number of migrations; it now expects V10 (10 on a clean database, V5 to V10 on the upgrade path). This follows the new migration; no assertion was removed.

## Not done / for people
- Independent review (the coordinator); the author's own findings are W35-F-01 to W35-F-09 in `doc/content/qa/ai-log.md`, all pending.
- Xray: create the five atomic Tests from `WW-35-xray-gherkin-tests.csv` (session scratchpad), then replace `@TEST_WW-50` in the feature with their keys.
- Product Owner confirmation of decisions W35-D1 to W35-D11 (spec.md), in particular W35-D7 (battery is not a release condition, US15 AC7 vs BR18) and W35-D10 (who releases a vehicle kept by a fault).
- No manual pass on a real phone has been done. Jira status, PR, review and merge are for people.
