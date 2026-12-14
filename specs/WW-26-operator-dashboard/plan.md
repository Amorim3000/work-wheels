# Implementation Plan: WW-26 — Fleet operator dashboard

**Branch:** `WW-26-operator-fleet-dashboard` (from the WW-116 head) | **Spec:** [spec.md](spec.md) | **Status:** Draft

## Summary
Add the first classes of the `reporting` module: a pure read model that counts vehicles by state, active flag, type and client with a shortage rule, and a ticket summary, served by two fleet-manager endpoints. The data comes from three new read-only interfaces in the `api` packages of `fleet`, `maintenance` and `organization`. The Fleet Overview's demonstration panel is replaced by the dashboard.

## Technical context
Java 21, Spring Boot 4, PostgreSQL 18, React 19 + Vite, Cucumber + Testcontainers, Playwright with `@axe-core/playwright`. Patterns reused (verified in code): the hexagonal layout of `fleet` and `maintenance`, `TelemetryArchitectureTest` and `MaintenanceArchitectureTest`, `LatestTelemetryQuery` (a read interface in an `api` package), `VehicleFixtures` (state and allocation written through the repository), `Problems`, `MaintenanceProperties`.

## Constitution check
Domain code free of Spring/JPA/MQTT; `reporting` uses only `api` packages and no write operation; injected `Clock`; tests written first and independent of the implementation (exact counts from fixtures in a fresh organization); no threshold or policy changed (the near-deadline rule and SLA hours are WW-116's); synthetic data only; no Jira or Xray changes by the agent.

## Design
### New read interfaces (no write methods)
- `fleet.api.FleetInventoryQuery.inventory()` returns `FleetInventory(states, types, vehicles)`; `InventoryVehicle(id, type, state, active, organizationId)`. Implemented by `fleet.application.FleetInventoryService` (read-only transaction in the **caller's** tenant scope) over a new port method `VehicleRepository.findAllStatuses()`, one JPQL projection (one statement, no attribute loading).
- `maintenance.api.TicketSummaryQuery.summary()` returns `TicketSummary(open, unassigned, nearDeadline)`. Implemented by `TicketService.summary()`; the list flag and the summary share one private time rule, `isWithinDeadlineThreshold`; the list adds "unassigned" and the summary counts every unresolved ticket (W26-D1, PO 2026-12-10).
- `organization.api.ClientDirectory.clients()` returns `ClientOrganization(id, name)`; implemented by `Organizations` (existing `listClients`).

### Module `reporting` (`app/backend/src/main/java/pt/ua/workwheels/reporting/`)
- `domain` (pure): `VehicleFacts`, `Client`, `DashboardFilter`, `ShortagePolicy` (W26-D3, W26-D4), `FleetOverview` with `of(...)` (W26-D5, W26-D6), `ClientCount`, exceptions `DashboardValidationException(field, message)` and `UnknownClientException`.
- `application`: `FleetDashboardService` (reads the clients and the vehicles in one read-only REPEATABLE READ transaction, validates the filter against the inventory and the directory, builds the overview; `tickets()` delegates to `TicketSummaryQuery`), `TicketPanel` record with the read time.
- `adapter/web`: `FleetDashboardController` (`/api/v1/dashboard/fleet`, `/api/v1/dashboard/tickets`), response records, `DashboardExceptionHandler`.
- `config`: `ReportingProperties` (`work-wheels.reporting.shortage-threshold` 0; `available-requires-active` was removed on 2026-12-10 by PO decision) and `ReportingConfiguration`.

### Security
`SecurityConfiguration.routes()`: GET and HEAD `/api/v1/dashboard/fleet`, `/api/v1/dashboard/tickets` → `FLEET_MANAGER` (appended after the ticket routes).

### Frontend (`app/frontend/src`)
- `pages/Dashboard.tsx`: `FleetDashboard` with a filter form (client, type), state counts (`dl.stats`), active/inactive, type counts, client table with shortage rows (badge "Shortage" plus row highlight), ticket panel with a link passed in by `Areas.tsx` (the existing `SectionLink`), "as of" time and Refresh. Loading `role=status`, failure `role=alert`, unavailable counts read "Unavailable".
- `pages/dashboardFormat.ts` (pure, `.test.ts`): labels, query string, count text, shortage sentence, error wording.
- `Areas.tsx`: the Overview renders `FleetDashboard` instead of the demonstration `Stats`.
- `styles.css`: appended rules with existing tokens only (`tr.shortage`, filter row).

### Tests (written first)
- Unit: `FleetOverviewTest`, `ShortagePolicyTest`, `FleetDashboardServiceTest` (fakes of the three read interfaces), `TicketSummaryTest` for `summary()`, `ReportingArchitectureTest`.
- Integration: `DashboardApiIT` (fixture with every state in a fresh client organization, a second client, unallocated vehicles, filters, shortage, ticket counts, role matrix incl. HEAD, filter errors), `DashboardConcurrencyIT` (US5, including states swapped in transactions), `DashboardSnapshotIT` (a change committed between the two reads), `FleetInventoryIT`-style check of tenant scope inside `DashboardApiIT`.
- Cucumber: `features/reporting/fleet-dashboard.feature`, `@REQ_WW-26`, every scenario tagged with the key of its criterion's Test (AT-US06-AC1 to AC5 = WW-154 to WW-158), glue `DashboardSteps`.
- E2E: `app/e2e/tests/dashboard.spec.ts` (axe, phone width, filters, shortage, ticket link, unavailable states) and two rows in the matrix of `authorization.spec.ts`.

## Validation and handoff
`make verify` and `make e2e` (serialised with `flock`). Manual pass by a person at http://localhost:3000 as `ines.duarte`. Self-review findings in `doc/content/qa/ai-log.md` (section 11, dispositions pending); independent review by the coordinator.

## Complexity tracking
Three small read interfaces instead of widening `FleetApi`/`MaintenanceApi`: the existing interfaces carry write and system-scope operations, and their test doubles in other branches would all need the new methods.
