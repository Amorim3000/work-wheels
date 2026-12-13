> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved (QA Manual §2.3 approval of spec and plan pending). Pending: see [spec.md](spec.md) status line.

# Implementation Plan: WW-33 — Relocate vehicles between hubs

**Branch:** `WW-33-relocate-vehicles` | **Date:** 2026-12-07 | **Spec:** [spec.md](spec.md)
**Input:** [spec.md](spec.md), [review-questions.md](review-questions.md), cross-cutting register XD-01, XD-03, XD-13, XD-14, XD-16, XD-17, XD-20. Engineering choices here are **Engineering recommendations** unless labelled otherwise; product choices are taken from the spec with their provenance.

## Summary

A fleet manager opens a relocation ticket (a WW-116 ticket of kind `RELOCATION` plus a route) and assigns it with the WW-116 assignment. The assigned technician moves it through the WW-35 workflow. WW-35's start and resolve transitions call this story's relocation effects for kind `RELOCATION`:

- **start** (ASSIGNED → IN_PROGRESS), as the RELOCATION `onStart` hook inside the WW-35 transition: maintenance advisory lock and ticket already held by WW-35, then lock the vehicle; check state `AVAILABLE`, current hub = origin, no unfinished booking (WW-30 query); clear `currentHub`.
- **complete** (IN_PROGRESS → RESOLVED), as the `onResolve` hook: advisory lock and ticket held by WW-35, then lock the vehicle, then the destination hub through the WW-105 capacity check (BR11 only, XD-01); set `currentHub` = destination.

Each step is one local transaction; a refusal rolls back that step only (XD-13).

## Technical context (from `origin/main` @ cf86b0f and PR #84 head `de0866e`)

- **Stack:** Java 21, Spring Boot 4, Spring Data JPA, Flyway, PostgreSQL (Testcontainers), Cucumber, React + Vite, Playwright + axe.
- **Fleet today:** `vehicle` table (V1) with states `AVAILABLE|RESERVED|IN_USE|MAINTENANCE|RETIRED`, `organization_id` = allocation, `active` (V5). No hub column or table. Optimistic `@Version` only (`VehicleEntity.java:33`); no `SELECT … FOR UPDATE` anywhere.
- **FleetApi today** (`fleet/api/FleetApi.java`): `findByIdentifier`, `markUnderMaintenance`, `registerIfAbsent`; `SystemFleetApi` binds `TenantContext.system` before its own transaction.
- **Tenancy:** RLS on `vehicle` (V7); tenant scope set by `TenantTransactionManager` before the transaction (XD-16). `TECHNICIAN` and `FLEET_MANAGER` are cross-organization operator roles (`iam/TenantContextFilter.java:38`).
- **PR #84 (WW-116, open):** `maintenance` module, `maintenance_ticket` (V9) with kind, status `OPEN|ASSIGNED|IN_PROGRESS|RESOLVED`, `fault_category` (`RELOCATION` for relocations), unique partial index `uq_ticket_unresolved (vehicle_id, fault_category) WHERE status <> 'RESOLVED'`, RLS. Errors already follow XD-14 (`422 VALIDATION_FAILED`, `409` for state refusals). `TicketService.open` is idempotent (returns `EXISTING`/`ESCALATED`) and runs its own transactions.
- **WW-35 (in progress, Nuno Costa):** transitions IN_PROGRESS/RESOLVED by the assigned technician, history entries, idempotent retries.
- **Not on main:** WW-105 hubs/`currentHub`/capacity check; booking module (WW-30); trips (WW-87/88).

## Implementation record (2026-12-13)

Implemented before this plan and the spec were approved (QA Manual §2.3), on the responsible person's explicit
authorization; the approval is still pending and this is a recorded process deviation. Where the code differs from the
plan below:

- **WW-35 hook.** The `onStart`/`onResolve` interface agreed for WW-35 was not in the code, so this story added it
  (`maintenance.application.TicketKindEffects`), implemented by `RelocationService`.
- **Booking query.** `booking.api` does not exist. The consumer owns the port,
  `maintenance.api.VehicleBookingsQuery`, as `organization.api.PersonBookingsPort` already does. There is no
  production implementation; an architecture test fails once booking classes exist without one. FR-008 and FR-009 are
  **not demonstrated**: only the consumer is tested, with a source controlled by the test.
- **Generic ticket endpoint.** The refusal of kind `RELOCATION` is in the web adapter (`TicketController`), the only
  caller besides telemetry, which opens repairs only.
- **Where the sections below say `booking.api`,** read `maintenance.api.VehicleBookingsQuery`.
- **Tests.** Tenant isolation is checked inside `RelocationApiIT`; there is no separate `RelocationTenantIsolationIT`.
- **Trip start.** There are no trips yet. A trip start must refuse a vehicle with a transit marker (WW-87).

## Constitution check

| Principle | Status |
| --- | --- |
| 1. QA process | Design maps every AC to tests (test-strategy.md). Gate for implementation fails until the AC2/AC3 rewording and Q2/Q4/Q5 are PO-approved and the developer contracts are agreed. |
| 2. Domain isolation | `maintenance` calls `fleet.api` and `booking.api` (query only); `fleet` calls `organization.api` for capacity; Table 4.4 direction; no module imports `maintenance`. |
| 3. Feature scope | No cross-organization move, no destination change, no cancellation, no multi-vehicle tickets, no booking reassignment. |
| 4. Testing integrity | Concurrency tests assert committed rows and codes. |
| 5. Secrets/privacy | Synthetic data only. |

## Module placement

```text
app/backend/src/main/java/pt/ua/workwheels/
├── maintenance/                              # created by WW-116 (PR #84)
│   ├── domain/RelocationRoute.java           # origin, destination; origin ≠ destination
│   ├── domain/RelocationRouteRepository.java
│   ├── application/RelocationService.java    # create (ticket + route, one tx); start/complete effects called by WW-35 for kind RELOCATION
│   ├── adapter/persistence/…RelocationRoute…  # side table
│   └── adapter/web/RelocationController.java # POST /api/v1/relocations, GET route
├── fleet/api/VehicleHubs.java                 # WW-105's interface; + startRelocation, completeRelocation (contracts/fleet-relocation-port.md)
└── iam/SecurityConfiguration.java             # + /api/v1/relocations gates
app/backend/src/main/resources/db/migration/V<next free at rebase>__relocation_route.sql   # route side table + vehicle.relocating_to_hub_id
app/frontend/src/pages/Tickets.tsx             # route fields on the WW-116 page; start/complete buttons come from WW-35
```

Fleet owns the vehicle row and `currentHub`; maintenance owns ticket and route and never writes `vehicle` directly. The two fleet methods are operation-specific and built on WW-105's internal primitives (vehicle lock, capacity check); there is no second capacity path (XD-13, C2).

## Data and migration

See [data-model.md](data-model.md). Migration list: relocation route side table (keyed by `ticket_id`) + vehicle column `relocating_to_hub_id` (transit marker, Developer contract with WW-105). One migration named by purpose ("relocation route"), taking the next free Flyway number at rebase time (XD-20): V9 is taken by PR #84 and WW-105 takes another.

## RLS and two-tenant isolation (XD-16)

- Route table carries `organization_id` with ENABLE + FORCE RLS and the same policy as `vehicle` (V7) and `maintenance_ticket` (V9).
- Tenant context set before the transaction; no switch to `TenantContext.system(...)` inside a running transaction.
- Tests with an application user without BYPASSRLS; two organizations, two hubs each.

## Transactions and locks (XD-13, XD-17)

Lock order for all steps: **maintenance advisory lock (per vehicle) → ticket → vehicle → hub** (the `maintenance_ticket` row is the "ticket" of the global order; the advisory lock is WW-35's `withVehicleLock`, agreed in PR #106 on 2026-12-10). A refused effect throws inside the transition, so WW-35 writes neither the status change nor the history row.

| Step | Transaction | Locks | Checks | Effect |
| --- | --- | --- | --- | --- |
| Create | `RelocationService.create` | maintenance advisory lock (every ticket insert takes it), then the ticket and route insert in that one transaction (`withVehicleLock`); WW-116 uniqueness index | FR-004, FR-005, `VEHICLE_IN_TRIP`, FR-014 (read only; start re-checks) | ticket OPEN + route |
| Start | WW-35 start transaction | ticket → vehicle | ticket ASSIGNED and caller = assignee (WW-35); vehicle `AVAILABLE`, current hub = origin, no unfinished booking (read under the vehicle lock) | ticket IN_PROGRESS, `currentHub` = null, `relocating_to_hub_id` = destination; no hub lock needed to leave |
| Complete | WW-35 resolve transaction | ticket → vehicle → hub | ticket IN_PROGRESS; vehicle not `IN_USE`; marker = destination; destination in vehicle's organization; BR11 via WW-105 (`Propagation.MANDATORY`) | ticket RESOLVED, `currentHub` = destination, marker cleared |

- **Bookings without a booking lock.** Booking creation locks the vehicle (ADR 0003). Start reads unfinished bookings after taking the vehicle lock, so a booking committed first is seen and the start is refused; a booking waiting on the lock sees `currentHub = null` afterwards and must not take the vehicle (WW-30 contract: candidates checked at the booking's hub under the vehicle lock). No booking rows are locked, which keeps the order of XD-17.
- **Idempotency** by ticket status under the ticket lock: start on IN_PROGRESS and complete on RESOLVED return the current state, no history entry (WW-35 AC4).
- **BR23 not called.** Relocation changes neither `F` nor `C` (XD-01). A concurrent capacity change serializes with completion on the hub row lock (WW-105/WW-23 lock organization → hub; completion locks hub last).
- The lock order is a proposal; deadlock freedom is not claimed as proven. Concurrency tests with independent transactions check each pair.

## API shape (Q8, Developer contract with WW-116)

- `POST /api/v1/relocations` creates ticket and route in one transaction (using the ticket domain and repository, reusing `Ticket.open` validation and SLA). The generic `POST /api/v1/tickets` refuses kind `RELOCATION` (one validation in WW-116), so no route-less relocation tickets exist.
- Assignment: WW-116 endpoint unchanged. Start/complete: WW-35 endpoints; WW-33 adds no transition endpoint.

## Risks

| Risk | Effect | Mitigation |
| --- | --- | --- |
| PR #84 or WW-35 change before merge | Plan drifts | Re-read at merge; tasks name behaviours, not lines |
| WW-105 capacity contract late | Completion cannot be built | Implementation blocked until WW-105 plan approved |
| WW-30 not available in I4 | FR-008/FR-009 cannot be integrated | Until bookings exist there are none to check; integrated acceptance of WW-33 not declared before the WW-30 contracts exist |
| PO rejects the AC2/AC3 rewording | Q1 returns to "no transit phase" | Only the start effect changes (no `currentHub` clear); the transit marker `relocating_to_hub_id` becomes unnecessary and is dropped from the migration (and WW-105's guard with it) |
| No pessimistic vehicle lock yet (I8) | ADR 0003 not implemented | The first story that needs it (likely WW-105 placement) adds `findByIdForUpdate`; one shared implementation |
| Vehicle stays "in transit" while physically at a full destination (Q4) | B is physically one over its counted occupancy until retry | Accepted by reviewer; shown to the PO with the AC3 rewording |

## Complexity tracking

No constitution violation requires justification. No new module, broker, distributed lock, cache or state machine.
