# WW-28 evidence

No secrets, no invented results. Sections marked **pending** have not been done and carry no result.

| Evidence | Status |
|---|---|
| CI on the PR head | **pending**: not pushed yet |
| Xray execution | **pending**: WW-43 must first be split per criterion (tasks T002) |

## Automated results (local, 2026-12-11)
- `mvn verify` in `app/backend`: **444 unit tests, 0 failures**; **258 integration/Cucumber tests, 4 failures**, all in `FlywayUpgradeIT`, which counts migrations and did not yet expect V11. Counts updated (11; V10 and V11; V5 to V11), then `FlywayUpgradeIT` re-run alone: 5 of 5 passed. The full suite was not re-run after that change.
- New suites: `TelemetryFaultTicketsTest` 16, `TelemetryServiceTest` 16 (6 new), `JdbcFaultOutboxIT` 5, `TelemetryFaultTicketIT` 6 (real Mosquitto and PostgreSQL), `TelemetryFaultTicketRunnerIT` 1. Architecture rules (`ArchitectureTest`, `MaintenanceArchitectureTest`, `TelemetryArchitectureTest`) pass.
- Negative control: with the outbox write disabled in `TelemetryService`, 5 of the 6 `TelemetryFaultTicketIT` tests failed; the AC4 test asserts an absence and passes either way. Code restored afterwards.
- `spotless:check` exit 0; `make docs-build` exit 0. Frontend and e2e were not run (backend-only change).
