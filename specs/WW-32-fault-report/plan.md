# Implementation Plan: WW-32 — Report a vehicle fault (first slice)

**Spec:** [spec.md](spec.md) | **Branch:** `WW-32-fault-report`, stacked on `WW-28-telemetry-faults` (#119)

## Approach

- `maintenance.application.FaultReportService` validates the report, resolves the identifier through `FleetApi.findByIdentifier`, checks the vehicle's organization against `TenantContext.current()`, and calls `TicketService.open`. No new table, no migration.
- `maintenance.application.FaultPriority` holds the W28-D1 table; `TelemetryFaultTickets.priority` now delegates to it, so telemetry and employee reports cannot drift.
- `maintenance.adapter.web.FaultReportController` (`/api/v1/fault-reports`), handled by `TicketExceptionHandler`; the role gate (EMPLOYEE) is in `SecurityConfiguration`.
- Frontend: `pages/FaultReport.tsx`, shown in `EmployeeArea`.

## Module boundaries

Maintenance uses only `fleet.api`, `organization.api` and `telemetry.api` (existing dependencies). `ArchitectureTest` is unchanged and passes.

## Tests

- Unit: `FaultReportServiceTest` (18), with expected priorities and deadlines written out from W28-D1 and the SLA table.
- Integration: `FaultReportApiIT` (10) through security, the tenant filter, row-level security and PostgreSQL.
- Acceptance: `fault-report.feature` (9 scenarios).
- Frontend: `FaultReport.test.ts` (4); e2e `fault-report.spec.ts` (4) and the authorization matrix.
