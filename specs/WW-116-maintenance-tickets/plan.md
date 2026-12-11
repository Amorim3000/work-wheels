# Implementation Plan: WW-116 — Open and assign maintenance tickets

**Branch:** `WW-116-Open-and-assign-maintenance-tickets` (from the dompurify fix, PR #82) | **Spec:** [spec.md](spec.md) | **Status:** Draft

## Summary
Add the `maintenance` module with a ticket aggregate, a V9 migration with row-level security, three role-gated endpoints and a Fleet-area UI panel. Follow the `fleet` module's hexagonal layout exactly. Blocking effects go through `fleet.api`.

## Technical context
Java 21, Spring Boot 4, PostgreSQL 18 (Flyway, next version V9), React 19 + Vite, Cucumber + Testcontainers, Playwright. Existing patterns (verified in code): `fleet/{api,domain,application,adapter/{persistence,web}}`, `VehicleController`/`VehicleExceptionHandler`, `PostgresTestConfiguration` (non-owner role so RLS is real), `TestTokens`, `VehicleFixtures`, `ArchitectureTest` and `TelemetryArchitectureTest`, `TenantContext` and `TenantTransactionManager`, `Problems`.

## Constitution check
Domain code free of Spring/JPA/MQTT; modules use only `api`; injected `Clock`; tenant data under RLS with a two-organization test; Given/When/Then tests written first and independent of the implementation; no thresholds or policy changed (SLA hours are the approved defaults; the near-deadline threshold is an open decision, not assumed); no secrets or real data; no Jira transitions or Xray results by the agent.

## Design
### Module `maintenance` (`app/backend/src/main/java/pt/ua/workwheels/maintenance/`)
- `api`: `MaintenanceApi.openTicket(OpenTicketCommand)` returning `TicketRef(id, created)`, idempotent per vehicle+category, and `hasUnresolvedBlockingTicket(vehicleId)` (used by WW-88 at trip end and by WW-35 for BR18). Exists now so WW-28, WW-32, WW-35 and WW-88 reuse it; the first caller of `openTicket` is the controller.
- `domain` (no Spring): `Ticket` (immutable record with `open(...)`, `assignTo(...)`), `TicketKind`, `Priority`, `TicketStatus`, `SlaPolicy` (priority → `Duration`), `TicketRepository` (port), exceptions `TicketValidationException(List<FieldError>)`, `TicketNotFoundException`, `TicketVersionConflictException`, `NotATechnicianException`, `VehicleNotTicketableException`.
- `application`: `TicketService` (`@Transactional`, takes `Clock`, `FleetApi`, `MembershipService`, `SlaPolicy`, `TicketRepository`).
- `adapter/persistence`: `TicketEntity` (`@Version`), `TicketJpaRepository`, `PostgresTicketRepository` mapping the unique-index violation to "return existing".
- `adapter/web`: `TicketController` (`/api/v1/tickets`), `TechnicianController` (`GET /api/v1/technicians`), request/response records, `TicketExceptionHandler`.
- `config`: `MaintenanceProperties` (SLA hours P1/P2/P3 = 4/24/72; `near-deadline-fraction` default 0.25, decision D1). The near-deadline test lives in one domain function `SlaPolicy.isNearDeadline(createdAt, deadline, now, fraction)`; changing the rule means changing that function or the property only.

### Database (V9 `maintenance_ticket`)
Columns: `id uuid PK`, `vehicle_id uuid FK`, `organization_id uuid NULL`, `kind`, `priority`, `blocking boolean`, `fault_category text`, `description text`, `status` (CHECK of the four statuses), `assignee_subject text NULL`, `created_at`, `deadline`, `created_by text`, `version bigint`. Partial unique index `(vehicle_id, fault_category) WHERE status <> 'RESOLVED'`. Index `(status, deadline)`. `ENABLE` and `FORCE` RLS with a policy identical to `vehicle_tenant` (cross-organization flag OR `organization_id = app.organization_id`; null organization visible only with the cross-organization flag). Style of V5/V7/V8 followed.

### Cross-module changes
- `telemetry.api`: expose the fault categories of `FaultCatalog` read-only (e.g. `FaultCategories.all()` returning code, category key and blocking flag, and `categoryOf(code)`), implemented by delegating to `FaultCatalog`; extend the catalog table with the category keys (BRAKES, BATTERY, MOTOR, SAFETY, COSMETIC_BODY, COSMETIC_SADDLE, UNKNOWN) without changing any blocking result; `FaultCatalogTest` must still pass unchanged. No second copy of the table in `maintenance`.
- `FleetApi`: add `findById(UUID)` returning a snapshot `(id, identifier, state, active, organizationId)`. Update `FakeFleet` and the anonymous `FleetApi` in `TelemetryServiceTest` (they implement the whole interface).
- `organization.api.MembershipService`: add `findByRole(Role)` for the technician picker; assignment validates with the existing `findBySubjectAndRole`.
- `SecurityConfiguration.routes()`: `POST/GET /api/v1/tickets`, `PUT /api/v1/tickets/{id}/assignee`, `GET /api/v1/technicians` → `FLEET_MANAGER` (HEAD rules included). PUT is used for assignment because CORS allows only GET/POST/PUT.
- `ArchitectureTest`-style rules for the new module (domain purity; other modules use only `maintenance.api`).

### Blocking effect and in-use vehicles (D2, WW-107 D-04)
On open with `blocking=true`: `RETIRED` → 409; otherwise the ticket is created and `fleet.markUnderMaintenanceUnlessInUse` decides on the real state at the moment of the move: `IN_USE` is left as is (trip continues; WW-88 asks `hasUnresolvedBlockingTicket` at trip end), `AVAILABLE`/`RESERVED` go to maintenance, others are untouched. The existing telemetry path still moves an in-use vehicle at once; that conflict is for WW-28 and is not changed here.

### Atomicity
*Changed on 2026-12-11 (W116-F-26, decisions E3 and E6 of the [WW-153 register](https://github.com/Amorim3000/work-wheels/blob/WW-153-consolidated-review-decisions/doc/content/requirements/review-decisions-i4.md#engineering-decisions-taken-by-francisco-correia-2026-12-11), agreed in PR #84).* Opening is one transaction holding the vehicle's maintenance lock (`TicketRepository.withVehicleLock`, a PostgreSQL advisory lock per vehicle, the same as WW-35): lock, then `FleetApi.findByIdForUpdate` (the vehicle row stays locked, so organization and `RETIRED` hold until commit), then insert or escalate the ticket, then the guarded block on the same row. Fleet calls join that transaction. Every ticket insert and update takes the lock, so concurrent opens of a vehicle wait for each other. The unique index stays as the backstop: if it refuses an insert, the request is answered from the winner's ticket in a new transaction, never with a 500. Open is still idempotent per vehicle and category.

### Frontend (`app/frontend/src`)
- The ticket form and list are the Maintenance section of the Fleet area, at `/app/fleet/tickets`, reached through a section navigation (tabs Overview and Maintenance) under the Fleet title on both views, so it is one click away and the Fleet page is not crowded (see the implementation notes). No new primary nav link. `App.tsx` matches an area by its path or a page path below it. New components: `FleetHeader`, `SectionLink` and `FleetTicketsPage` in `Areas.tsx`; `MaintenanceTickets`, `OpenTicketForm`, `TicketList`, assignment select per row in `pages/Tickets.tsx`. Use `api()`, `ApiError.code` message mapping, `.panel`, `aria-label` on panels and forms, labels wrapping inputs, `role=status/alert`.
- Add to `styles.css` (existing tokens only): table, priority/status badge, near-deadline row highlight, empty state. Add a small time-left/date formatter with a `.test.ts`.
- No new nav link (e2e asserts one per role).

### Tests (written first)
- Unit: `SlaPolicyTest`, `TicketTest` (opening, deadline boundaries, assignment rules; names carry BR6/BR16), `TicketServiceTest` with a fixed `Clock` and in-memory ports.
- Integration: `TicketApiIT` (open, duplicate, concurrent duplicate, effect on vehicle, role matrix, assignment, version conflict, validation), `TicketRlsIT` and `TicketTenantIsolationIT` (two organizations, non-owner role), `MaintenanceArchitectureTest`.
- Cucumber: `features/maintenance/ticket-opening.feature`, `@REQ_WW-116`, scenarios tagged `@TEST_WW-139` to `@TEST_WW-144` (one atomic Test per criterion, D7), glue in `acceptance/`.
- E2E: `app/e2e/tests/tickets.spec.ts` (open and assign flow, with an axe check; `@axe-core/playwright` is not installed in `app/e2e` yet, so adding it is a dev-dependency change to be called out in the PR and checked by the Trivy scan) and the authorization matrix entries.

## Validation and handoff
`make test`, `make integration`, `make frontend-build`, `make verify`, `make e2e`, then a manual pass at http://localhost:3000 as `ines.duarte`, `marta.oliveira` and `carlos.mendes`. Independent AI review of the diff, findings recorded in `doc/content/qa/ai-log.md`. PR from the template with the pending items and the temporary dompurify commit noted. Human review and merge; Xray import afterwards; Jira transitions by the user.

## Complexity tracking
One new module and one table; no new framework or UI library. `MaintenanceApi` is slightly ahead of need (first caller is this story's controller) because WW-28 and WW-32 must reuse the same idempotent opening; no other speculative code.

## Implementation notes (2026-12-06, where the code differs from the design above)
- `MaintenanceApi` exposes only `hasUnresolvedBlockingTicket`; `openTicket` is added when WW-28 or WW-32 needs it (no caller yet).
- ~~`TicketService` is not `@Transactional`~~ Replaced on 2026-12-11 by one locked transaction per open (see Atomicity).
- `organization_id` on the ticket has no foreign key, like `vehicle.organization_id` (V1); the first draft had one and the isolation tests showed it did not fit.
- `FleetApi.markUnderMaintenance` now retries on an optimistic-lock conflict (found by the concurrent-open test); `FleetApiIT` covers it directly.
- Exceptions are `VehicleRetiredException` and `TicketVehicleNotFoundException` (not `VehicleNotTicketableException`); the category rule (D3) lives in `TicketService`, so the domain stays free of `telemetry.api`.
- The technician picker lists `subject` and department: display names live in Authentik, not in the local database. (Superseded 2026-12-06: names are read from the Authentik admin API through `organization.api.PersonDirectory`, best effort with the subject as fallback.)
- Navigation went through three forms after the manual pass: a page behind a small link (hard to find), then a panel on the crowded Fleet page (too much on one screen), and finally a section navigation (Overview, Maintenance) under the Fleet title with the tickets on their own view at `/app/fleet/tickets`. The primary navigation still has one link per role.
- (Superseded 2026-12-06: the options now come from `GET /api/v1/tickets/categories`, which returns the catalogue keys, their severity and `UNKNOWN`; the UI keeps only the wording.) The repair category options in the UI were a list of the six catalogue keys plus `UNKNOWN`; the backend validates them against the catalogue. A `GET` of the categories would remove that copy.

## Changes after the first push (2026-12-06)
- **D8 escalation:** `Ticket.escalate` and `TicketService.open`: a stricter repeat raises the existing ticket (priority, blocking, deadline never later). The open response carries `outcome`.
- **Technician scope and names:** `MembershipService.findOperatorMembersByRole` feeds the picker and the assignment check; `organization.api.PersonDirectory` (implemented over the Authentik admin API, best effort) supplies display names.
- **Categories endpoint:** `GET /api/v1/tickets/categories` (fleet manager) from `telemetry.api.FaultCategories.categories()`.
- **Review fixes (PR #84 and a second review):** `VehicleBusyException` (409 `VEHICLE_BUSY`) when the vehicle retries run out; a stricter repeat that cannot be stored is a retryable 409; the block always goes through the guarded fleet move (the snapshot is never used to skip it); an identical concurrent assignment is answered 200; the 409 version conflict carries `currentVersion`; no `Location` header (there is no GET by id); the list shows the deadline and the fault category and names each row for assistive technology; load failures of vehicles, technicians and categories are shown.
- **Near-deadline** is measured against the SLA window of the current priority, so a raised ticket is not judged by its original creation time.
