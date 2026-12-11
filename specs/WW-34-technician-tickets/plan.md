# Implementation Plan: WW-34 — Technician ticket list

**Spec:** [spec.md](spec.md). Built on the `maintenance` module of WW-116; modular monolith rules of `AGENTS.md` apply.

## Backend (`app/backend/src/main/java/pt/ua/workwheels/`)
- `maintenance/domain`: `TicketOrder` (the technician comparator: priority, deadline, createdAt, id); `TicketRepository.findUnresolvedAssignedTo(subject)`.
- `maintenance/application`: `TechnicianTicketService` (own list, detail, freshness) with `TechnicianTicketView` and `TechnicianTicketDetail`; depends on `TicketRepository`, `FleetApi`, `LatestTelemetryQuery`, `Clock`.
- `maintenance/adapter/persistence`: JPA query for the assignee.
- `maintenance/adapter/web`: `TechnicianTicketController` (`/api/v1/technician/tickets`), request subject from `Identity.subject`; `TicketExceptionHandler` extended to this controller.
- `maintenance/config`: bean wiring and `work-wheels.maintenance.telemetry-stale-after` (default `PT50S`).
- `iam/SecurityConfiguration.routes()`: both GET routes (and HEAD) to `TECHNICIAN`.
- Row-level security needs no change: the technician token already gets the operator scope (`TenantContextFilter`), and the query is also filtered by assignee.

## Frontend (`app/frontend/src`)
- `pages/MyTickets.tsx` replaces the demonstration panel in `TechnicianArea`: list, group-by-hub toggle, detail panel; `pages/ticketFormat.ts` gains the freshness and hub helpers (unit-tested). Mobile first, existing tokens only.

## Tests (written before the code)
- Unit: `TicketOrderTest`, `TechnicianTicketServiceTest`. Integration: `TechnicianTicketApiIT`. Gherkin: `features/maintenance/technician-tickets.feature` with `TechnicianTicketSteps`. e2e: `technician-tickets.spec.ts` (phone viewport, axe) and rows in `authorization.spec.ts`. Vitest for the helpers.

## Xray
- Atomic Gherkin Tests per criterion (CSV in the session scratchpad, imported by the owner); the scenarios are tagged with the atomic Tests WW-146 to WW-150 (umbrella WW-49 stays linked to the story).
