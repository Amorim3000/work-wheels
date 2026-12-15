# Implementation Plan: WW-35 — Start and resolve maintenance tickets

**Spec:** [spec.md](spec.md). Built on the `maintenance` module of WW-116 and WW-34; modular monolith rules of `AGENTS.md` apply.

## Backend (`app/backend/src/main/java/pt/ua/workwheels/`)
- `maintenance/domain`: `Ticket.startWork` and `Ticket.resolve` (pure, with actor and time) returning a `TicketTransition`; `TicketChange`, `TicketEvent`, `TicketEventType`; `TicketTransitionException`; `TicketWorkPolicy` (W35-D3, W35-D6) with its enums. `TicketRepository` gains `update(ticket, change)` (replaces `update(ticket)`), `history(ticketId)` and `withVehicleLock(vehicleId, work)`; `insert` also writes the `OPENED` row.
- `maintenance/application`: `TicketWorkService` (change status, history for the technician and the operator, the BR18 release with the post-commit fault check), `StatusChange` and `VehicleRelease`. `TicketService` records `ASSIGNED` and `ESCALATED` with the actor.
- `maintenance/adapter/persistence`: `TicketEventEntity`, `TicketEventJpaRepository`; `PostgresTicketRepository` writes the history row in the same transaction and takes `pg_advisory_xact_lock` on the vehicle in every write.
- `maintenance/adapter/web`: `PUT /api/v1/technician/tickets/{id}/status`, `GET /api/v1/technician/tickets/{id}/history`, `GET /api/v1/tickets/{id}/history`; `TICKET_TRANSITION_INVALID` in `TicketExceptionHandler`.
- `maintenance/config`: no WW-35 settings (the two first planned, `resolve-from-assigned` and `release-fault-reading`, were removed on 2026-12-10 by PO decision).
- `fleet`: `Vehicle.releaseFromMaintenance`, `VehicleRepository.findByIdForUpdate` (pessimistic lock), `VehicleService.releaseFromMaintenance`, `FleetApi.releaseFromMaintenance` in `SystemFleetApi`. No change to the existing operations.
- `iam/SecurityConfiguration.routes()`: the three routes (and HEAD for the GETs).
- Flyway `V10__ticket_event.sql`: table, unique key, indexes, append-only trigger, RLS ENABLE + FORCE + policy following the ticket, back-filled `OPENED` rows.

## Frontend (`app/frontend/src`)
- `pages/MyTickets.tsx`: "Start work" / "Resolve" in the detail panel, busy state, messages, reload after conflicts, history list. `pages/ticketFormat.ts`: `nextAction`, `releaseMessage`, `historyLine`, new error messages, `reloadsListAfter` extended; vitest.

## Tests (written before the code)
- Unit: `TicketTransitionTest` (domain), `TicketWorkServiceTest` (fixed clock, in-memory ports), `VehicleTest` release cases.
- Integration: `TicketResolutionApiIT` (HTTP + PostgreSQL), `TicketEventTenantIsolationIT` (RLS, append-only), `FleetApiIT` release cases.
- Gherkin: `features/maintenance/ticket-resolution.feature` with `TicketResolutionSteps`.
- e2e: `ticket-resolution.spec.ts` (phone, axe), rows in `authorization.spec.ts`.

## Xray
- Atomic Gherkin Tests per criterion (CSV in the session scratchpad, imported by the owner); scenarios carry the keys WW-159 to WW-163 (AT-US15-AC1 to AC5).
