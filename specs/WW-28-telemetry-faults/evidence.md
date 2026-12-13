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

