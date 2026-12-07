> Status: Draft for review, not approved. Prepared 2026-12-07.

# Implementation Plan: WW-33 — Relocate vehicles between hubs

**Branch:** `WW-33-relocate-vehicles` | **Date:** 2026-12-07 | **Spec:** [spec.md](spec.md)
**Input:** [spec.md](spec.md), [review-questions.md](review-questions.md). Every engineering choice below is **proposed, pending review**. Product decisions still open (Q1–Q7) are not resolved here; where a choice depends on them, the dependency is stated.

## Summary

A fleet manager opens a relocation ticket (a WW-116 ticket of kind `RELOCATION` plus a route: vehicle, origin hub, destination hub) and assigns it with the WW-116 assignment. Completion moves the vehicle's `currentHub` (WW-105) from origin to destination in one database transaction that locks the relocation, then the vehicle row (ADR 0003), then the destination hub through the WW-105 capacity check (BR11/BR23, F12). A completed relocation is recorded once; any repeat returns it unchanged (AC5).

## Technical context (from the code on `origin/main` @ cf86b0f and PR #84 head `de0866e`)

- **Language/stack:** Java 21, Spring Boot 4, Spring Data JPA, Flyway, PostgreSQL (Testcontainers for IT), Cucumber, React + Vite frontend, Playwright + axe E2E.
- **Fleet today:** `vehicle` table (V1) with `state` check `AVAILABLE|RESERVED|IN_USE|MAINTENANCE|RETIRED` (`db/migration/V1__vehicle.sql:9`), `organization_id` = allocation (V1 comment line 1), `active` flag (V5). **No hub column, no hub table.** Concurrency is optimistic (`VehicleEntity.java:33` `@Version`; `PostgresVehicleRepository.java:53` maps `OptimisticLockingFailureException`). No `SELECT … FOR UPDATE` exists anywhere.
- **FleetApi today** (`fleet/api/FleetApi.java:11-26`): `findByIdentifier`, `markUnderMaintenance`, `registerIfAbsent`. `SystemFleetApi` (`fleet/application/SystemFleetApi.java:20-49`) runs each call in `TenantContext.system`, deliberately not `@Transactional` because the tenant scope is bound when a transaction begins.
- **Tenancy:** RLS on `vehicle` (`V7__tenant_row_level_security.sql`), `app.cross_organization` / `app.organization_id` set by `TenantTransactionManager`. Operator roles are cross-organization.
- **Roles:** `organization/api/Role.java`: `ADMIN, FLEET_MANAGER, CLIENT_MANAGER, EMPLOYEE, TECHNICIAN`. Route gates live in `iam/SecurityConfiguration.java` (e.g. lines 118-121 for vehicles).
- **PR #84 (WW-116, open, not merged):** new `maintenance` module; `maintenance_ticket` table in **V9** with kind `REPAIR|RELOCATION|RECOVERY`, status `OPEN|ASSIGNED|IN_PROGRESS|RESOLVED`, `fault_category NOT NULL` (relocation uses `RELOCATION` as category, decision D3 of WW-116), unique partial index `uq_ticket_unresolved (vehicle_id, fault_category) WHERE status <> 'RESOLVED'`, RLS like `vehicle`. `TicketService` is not transactional across modules; `FleetApi` gains `findById → VehicleSnapshot(id, identifier, state, active, organizationId)` and `markUnderMaintenanceUnlessInUse`. Endpoints `POST /api/v1/tickets`, `PUT /api/v1/tickets/{id}/assignee`, `GET /api/v1/tickets`, `FLEET_MANAGER` only. Frontend page `pages/Tickets.tsx`.
- **WW-105 (not started):** will add hubs, `vehicle.current_hub` (D-05), `organization.api` hub query and the single BR11/BR23 check with the hub lock (F12).
- **Booking/trips:** no `booking` module on main. "Active trip" is visible to fleet only as `IN_USE` (WW-87 will add the transition).
- **Performance goals:** none specific in Table 3.1 / SLOs for relocation; it is a low-volume operator action. Must not add work to the booking/search path (SLO2 300 ms, ADR 0017).

## Constitution check

| Principle | Status |
| --- | --- |
| 1. QA process (Gherkin ACs, unit tests for domain, IT for adapters) | Pass in design: test-strategy.md maps each AC. **Fails as a gate for implementation** until Q1–Q4 are decided (AC2/AC3 scenarios carry `[NEEDS CLARIFICATION]`). Recorded, not resolved. |
| 2. Domain isolation (no Spring/JPA in domain; cross-module only via `api`) | Pass: `maintenance` calls `fleet.api` and `organization.api` only; `fleet` calls `organization.api` for capacity; no module imports `booking`. Domain classes are records/pure Java with an injected `Clock`. |
| 3. Feature scope | Pass: cross-organization relocation, multi-vehicle tickets, technician list, ticket resolution of other kinds are excluded. |
| 4. Testing integrity | Pass: concurrency tests assert committed rows and reason codes, not HTTP counts. |
| 5. Secrets/privacy | Pass: synthetic hubs/vehicles only. |

## Module placement (proposed, pending review)

```text
app/backend/src/main/java/pt/ua/workwheels/
├── maintenance/                       # created by WW-116 (PR #84)
│   ├── domain/Relocation.java         # route + completion; pure Java, invariants (origin ≠ destination, complete once)
│   ├── domain/RelocationRepository.java
│   ├── application/RelocationService.java   # create (opens a RELOCATION ticket via TicketService), complete (one tx)
│   ├── adapter/persistence/{RelocationEntity, RelocationJpaRepository, PostgresRelocationRepository}.java
│   └── adapter/web/{RelocationController, RelocationRequest, RelocationResponse, RelocationExceptionHandler}.java
├── fleet/
│   ├── api/FleetApi.java              # + relocate operation (contracts/fleet-relocation-port.md)
│   ├── api/RelocationRefusedException.java (or a result type)  # reason codes
│   └── application/VehicleService.java      # + locked move; uses organization.api capacity check (WW-105)
└── iam/SecurityConfiguration.java     # + /api/v1/relocations gates
app/backend/src/main/resources/db/migration/V<next>__relocation.sql
app/frontend/src/pages/Tickets.tsx     # relocation form fields and "complete" action (WW-116 page)
```

**Why the move lives in fleet:** fleet owns the vehicle row and `currentHub` (ownership matrix, D-05); maintenance owns the ticket and route. Maintenance never writes `vehicle` directly.

## Data and migration

See [data-model.md](data-model.md). One new table `vehicle_relocation` in the maintenance module, keyed by `ticket_id` (FK to `maintenance_ticket`). Migration: **next free Flyway version at merge time (V9 is taken by PR #84; WW-105 will also take one)**. No change to the `maintenance_ticket` table (consume, do not redesign WW-116). No change to `vehicle` beyond what WW-105 adds.

## RLS and two-tenant isolation

- `vehicle_relocation` carries `organization_id` (copied from the vehicle, like the ticket) with the same `USING`/`WITH CHECK` policy as `vehicle_tenant` (V7) and `maintenance_ticket_tenant` (V9, PR #84): `FORCE ROW LEVEL SECURITY`.
- Route validation: both hubs must belong to `vehicle.organization_id` (checked through `organization.api`, which is itself RLS-scoped per WW-105).
- Endpoints gated to `FLEET_MANAGER` (and `TECHNICIAN` for completion if Q3-B is chosen; a technician may complete only tickets assigned to them).
- Tests: two organizations A and B, each with two hubs. Client manager of A gets 403 on every relocation route; a B-scoped repository read returns no A relocation (RLS IT); an operator request A-vehicle → B-hub is refused with `CROSS_ORGANIZATION` and nothing is stored.

## Concurrency and locking (ADR 0003, ADR 0011, PR #80 review point 3 — tier c)

Proposed completion transaction (single `@Transactional` use case in `maintenance.application`, with fleet and organization calls joining it):

1. `SELECT … FROM vehicle_relocation WHERE ticket_id = ? FOR UPDATE`. If `completed_at` is set → return it (AC5, idempotent repeat; concurrent duplicates serialize here).
2. `FleetApi.relocate(vehicleId, originHubId, destinationHubId)`: `SELECT … FROM vehicle WHERE id = ? FOR UPDATE` (the same lock booking will take, ADR 0003); refuse `VEHICLE_IN_TRIP` if `IN_USE` (AC4; `RESERVED` per Q2); refuse `ORIGIN_MISMATCH` if `current_hub ≠ origin`; then the WW-105 capacity operation locks the destination hub row and checks count < effective capacity (BR11) and BR23 (refuse with the WW-105 reason code); update `current_hub`.
3. Set `completed_at`, `completed_by`; set the ticket `RESOLVED` per Q3.

**Lock order:** relocation → vehicle → hub. Booking: department → vehicle (ADR 0003). Return (WW-88): vehicle → hub (F12 as described in WW-88). Capacity change (WW-105/WW-23): organization → hub, per the global order proposed in WW-105 `contracts/capacity-check.md` (organization → department → vehicles → hubs). Every path that takes both takes vehicle before hub, so there is no lock cycle. Relocation does not change either side of BR23 (same organization), so it takes no organization lock. To be confirmed with the WW-105 F12 decision (Q9); see the cross-story review in review-questions.md.

**Tenant scope in one transaction:** `SystemFleetApi` binds the system scope *before* its own transaction; inside an existing transaction the outer scope applies. The completion runs under the operator's cross-organization scope, so the fleet call sees the row. If a technician completes (Q3), their scope is also cross-organization: `TECHNICIAN` is an operator role in `iam/TenantContextFilter.java:38`. Risk recorded below.

**Idempotency without a duplicate key on the vehicle:** idempotency is on the relocation row (step 1), not on "vehicle already at destination", because the vehicle could have reached the destination by another relocation.

**Interaction with WW-116's non-transactional open:** creation can reuse `TicketService.open` as is (its own transactions) and then insert the route; a crash between the two leaves a route-less relocation ticket. Proposed: create the ticket and the route in one transaction inside `RelocationService` using the ticket repository directly, keeping `Ticket.open` for validation and SLA. To agree with the WW-116 owner (Q8).

## Risks

| Risk | Effect | Mitigation |
| --- | --- | --- |
| PR #84 changes before merge (ticket fields, V9, `FleetApi`, `TicketService` structure) | Plan and tasks drift | Re-check the PR head before implementation; tasks reference behaviours, not line numbers |
| WW-105 contract not published / F12 undecided | Completion cannot be built | Implementation blocked until WW-105's plan is approved |
| Q1 decided as "transit at start" (Q1-B) | Two transitions, WW-35 dependency, AC2 reworded | Data model already has nullable timestamps; add `started_at` |
| Lock order differs in WW-105/WW-88 | Deadlocks under load | Agree order in WW-105 plan; deadlock test in IT |
| No pessimistic vehicle lock exists yet (I8) | ADR 0003 not yet implemented; whoever comes first introduces it | Add `findByIdForUpdate` in fleet persistence here if WW-30 has not; one implementation shared |
| Tenant scope inside a joined transaction | Fleet call sees no row under a narrower scope | IT with each allowed role |
| Relocation tickets counted in MTTR | KPI distortion | Note for WW-90 (only fault tickets count, ADR 0013) |

## Complexity tracking

No constitution violation requires justification.
