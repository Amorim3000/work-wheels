# WW-28 evidence

No secrets, no invented results. Sections marked **pending** have not been done and carry no result.

| Evidence | Status |
|---|---|
| CI on the PR head | **pending**: not pushed yet |
| Xray execution | **pending**: the Tests exist (AC1 = WW-43, AC2–AC7 = WW-167–WW-172) and the scenarios carry their `@TEST_` keys; nothing is imported until the Xray API key exists (results come from a green `push` run on `main`) |

## Automated results (local, 2026-12-11)
- `mvn verify` in `app/backend`: **444 unit tests, 0 failures**; **258 integration/Cucumber tests, 4 failures**, all in `FlywayUpgradeIT`, which counts migrations and did not yet expect V11. Counts updated (11; V10 and V11; V5 to V11), then `FlywayUpgradeIT` re-run alone: 5 of 5 passed. The full suite was not re-run after that change.
- New suites: `TelemetryFaultTicketsTest` 16, `TelemetryServiceTest` 16 (6 new), `JdbcFaultOutboxIT` 5, `TelemetryFaultTicketIT` 6 (real Mosquitto and PostgreSQL), `TelemetryFaultTicketRunnerIT` 1. Architecture rules (`ArchitectureTest`, `MaintenanceArchitectureTest`, `TelemetryArchitectureTest`) pass.
- Negative control: with the outbox write disabled in `TelemetryService`, 5 of the 6 `TelemetryFaultTicketIT` tests failed; the AC4 test asserts an absence and passes either way. Code restored afterwards.
- `spotless:check` exit 0; `make docs-build` exit 0. Frontend and e2e were not run (backend-only change).

## Cucumber scenarios (2026-12-13)

- `AcceptanceIT` (whole Cucumber suite): **60 scenarios, 0 failures**, of which 11 are new in `features/telemetry/telemetry-faults.feature` (AC2 ×6 including the unknown code, AC3, AC4, AC5 ×2, AC7).
- Negative control: with the outbox write disabled in `TelemetryService`, 10 of the 11 new scenarios fail; the AC4 scenario passes either way because it asserts that nothing happens. Code restored.
- The suite now starts the test Mosquitto broker (`CucumberSpringConfiguration`), because the ingestion port exists only while a source is enabled; scenarios call the port directly, so the MQTT path itself stays covered by `TelemetryFaultTicketIT`.
- **Partial criteria:** AC2 and AC3 in Jira also move a future booking (WW-30, not built). Their scenarios cover the vehicle and the ticket only, so a passing execution of WW-167 or WW-168 must be reported as the first slice, not as the whole criterion.


## AC6 operator alerts, third slice (2026-12-19)

Draft by Claude Code (Opus 5.5) for Nuno Costa, with the thresholds proposed on 2026-12-16 as defaults (15 points in 10 minutes, any movement, 24 h window, offline after BR5). They are configuration, not policy: the PO still decides W28-D3, and the values change only in `work-wheels.telemetry.alerts.*`.

- Unit: `AlertRulesTest` 11 tests and 1 jqwik property (nothing is raised during a trip), `TelemetryAlertServiceTest` 2, `TelemetryServiceTest` 18, architecture rules 19: **56 / 56**.
- Integration: `TelemetryAlertIT` **6 / 6** (real Mosquitto and PostgreSQL, operator membership token); `ExistenceHidingIT` 183, `AccessMatrixIT` 1462, `RouteCoverageIT` 1; `TelemetryBookingIT` 4, `TelemetryFleetEndToEndIT` 1, `JdbcLatestTelemetryStoreIT` 18.
- `AcceptanceIT`: **574 / 574**, 5 new scenarios in `features/telemetry/telemetry-alerts.feature` (`@TEST_WW-171`).
- Negative control: without the `inTrip` condition the jqwik property fails; code restored.
- Full `./mvnw -o verify`: 1423 unit tests passed; 3535 integration tests with **10 failures**:
  - `FlywayUpgradeIT` 6: it counts migrations and did not expect V29. Counts updated and a V29 upgrade test added; re-run alone **18 / 18**.
  - `TripDeadlineRaceIT` 1: passes alone (8 / 8), the known load flake W89-F-06.
  - `PaymentDuplicationIT` 3: also fails alone (2 of 17), and fails the same way on a clean checkout of `main` at `2691e726` (2 of 17, `releases that never settled`: one `DEPOSIT_RELEASE` left `PENDING` with no provider reference). Not caused by this branch, which does not touch billing or booking; reported separately for WW-87.
- Frontend: vitest **317 / 317**, `tsc` and lint pass.
- **Migration order:** V29, because V28 is WW-90's (#179). If this PR merges before #179, renumber one of them so `main` has no gap.
- e2e: `make e2e BASE_PROJECT=ww28 PORT_OFFSET=90` on a fresh isolated stack: **179 passed** (7.6 min), including the 3 new `vehicle-alerts.spec.ts` tests.
- Xray execution: **pending** (nothing imported; results come from a green `push` run on `main`).
