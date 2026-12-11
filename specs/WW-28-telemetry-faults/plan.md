# Implementation Plan: WW-28 — React to telemetry faults (first slice)

**Spec:** [spec.md](spec.md)

## Summary
Telemetry records every fault of an applied reading in an outbox, in the reading's transaction; maintenance drains the outbox on a background thread and opens each ticket with the existing `TicketService.open` (decisions E2, W28-D2).

## Design

### Telemetry (`app/backend/src/main/java/pt/ua/workwheels/telemetry/`)
- `V11__telemetry_fault_outbox.sql`: primary key `(vehicle_id, fault_category)`; a newer reading replaces the row and resets its attempts (conditional upsert, same rule as `vehicle_telemetry_state`). Not tenant-owned, no row-level security.
- `domain.FaultOutbox` (outbound port) and `api.PendingFaults` / `api.PendingFault` (read side for maintenance), both implemented by `adapter.persistence.JdbcFaultOutbox`.
- `TelemetryService.ingest`: on `APPLIED`, one entry per category (first code wins, unlisted → `UNKNOWN`, blocking) is recorded before the existing block.

### Maintenance (`app/backend/src/main/java/pt/ua/workwheels/maintenance/`)
- `application.TelemetryFaultTickets`: reads a batch, opens each ticket in system scope (no caller, ADR 0016), confirms or records the failure; priority table W28-D1.
- `config.TelemetryFaultTicketRunner`: one daemon thread, fixed delay, `SmartLifecycle`; properties in `MaintenanceProperties`.

### Why the outbox is safe under races
- Two readings of the same fault: the upsert keeps the newest; `done` deletes only the reading it handled.
- Two runners (two instances): both call `open`, which serialises on the vehicle's maintenance lock and returns the existing ticket (BR6, E6).

## Tests (written with the code)
- Unit: `TelemetryServiceTest` (`ww28…`), `TelemetryFaultTicketsTest` (AC2, AC3, BR6/D8 raise, W28-D1 table, retry, drop, isolation of failures, newer reading kept).
- Integration: `JdbcFaultOutboxIT` (SQL contract), `TelemetryFaultTicketIT` (MQTT → reading → block → outbox → ticket → resolve over HTTP; AC2–AC5, AC7), `TelemetryFaultTicketRunnerIT` (the background job is wired).
- Negative control: with the outbox write disabled, 5 of the 6 `TelemetryFaultTicketIT` tests fail (AC4 asserts an absence and passes either way).
