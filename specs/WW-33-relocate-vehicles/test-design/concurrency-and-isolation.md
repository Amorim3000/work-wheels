> Status: independent test design, 2026-12-11. Not executed. Written from the requirements only; no WW-33 implementation exists.

# WW-33 — Concurrency and tenant-isolation test design

Complements [WW-33-relocate-vehicles.feature](WW-33-relocate-vehicles.feature) (the scenarios tagged `@concurrency` are run by this harness). Integration tests on real PostgreSQL 18 (Testcontainers), backend connected as `workwheels_app` (checked at test start: `rolbypassrls = false`, not superuser).

## Technique

- **Forced interleaving.** Each operation runs in its own thread and transaction. A probe JDBC connection takes the lock that the first operation would hold (`pg_advisory_xact_lock(<vehicle key>)` for the maintenance advisory lock, `SELECT … FOR UPDATE` on the ticket, vehicle or hub row), or a latch in the service pauses the first transaction at a named point (after the vehicle lock, before the hub lock, before commit). The test polls `pg_stat_activity` until the second backend shows `wait_event_type = 'Lock'` (`wait_event` `advisory`, `tuple` or `transactionid`), then releases. Timeout 5 s fails the test. Each pair runs in both orders.
- **Free race.** Then 100 repetitions with one `CountDownLatch` releasing all threads, fresh rows each time.
- **Oracle on committed rows**, read in a new transaction in system scope: ticket status, ticket history rows, `vehicle.current_hub`, `vehicle.relocating_to_hub_id`, hub occupancy (count of vehicles whose current hub is the hub), effective capacity. Any `40P01` (deadlock) or lock timeout fails the test.
- **Lock order under test** (XD-17, agreed with the WW-35 developer in PR #106): relocation start and completion take `maintenance advisory lock (vehicle) → ticket → vehicle (→ hub)` inside WW-35's `withVehicleLock`. Other operations: booking creation `account → department → vehicle`; trip start `account → booking → trip → vehicle`; trip end `trip → vehicle → hub`; capacity change `organization → hub`; initial placement `vehicle → hub`. The tests check each pair; they do not prove global deadlock freedom.

## Invariants checked after every case

- R1: occupancy of every hub ≤ its current effective capacity (BR11).
- R2: a RESOLVED relocation has exactly one RESOLVED history row and its vehicle's current hub is the destination (unless a later move happened); an IN_PROGRESS relocation has exactly one IN_PROGRESS row and no RESOLVED row.
- R3: `relocating_to_hub_id` is set iff the vehicle's relocation is IN_PROGRESS (proposal XD-13; under the official reading the column is unused, see the WW-33 contract note).
- R4: no vehicle has both a current hub and a transit marker; no vehicle with a transit marker is `IN_USE` or `RESERVED` on a new booking.
- R5: each failed step leaves ticket, vehicle and hub exactly as before the step (compare full row snapshots).

## Concurrency cases

| # | Race | Expected outcome per order | Invariants | Needs |
| --- | --- | --- | --- | --- |
| K1 | **Two completions of the same relocation** (5 parallel calls, assigned technician) | All return 200 `RESOLVED`; one effect: destination +1 once, one RESOLVED row. Serialized by the advisory lock, then the ticket status check | R1, R2 | WW-35 |
| K2 | **Two starts of the same relocation** | All 200 `IN_PROGRESS`; one IN_PROGRESS row; origin −1 once (proposal) | R2, R3 | WW-35 |
| K3 | **N completions of different vehicles into one free place** (South 7/8, N = 2 and N = 5) | Exactly one 200; N−1 get `409 HUB_FULL` and stay IN_PROGRESS with no new history row; South 8/8. Serialized on the hub row lock | R1, R2, R5 | WW-105 |
| K4 | **Completion vs capacity decrease of the destination** (South 7 of rule 8; client sets rule 7) | Completion first: South 8/8, then the decrease is refused (below occupancy, XD-03). Decrease first: rule 7, completion `HUB_FULL`. Never 8 vehicles with rule 7 | R1 | WW-105, WW-23 |
| K5 | **Completion vs a trip return to the same last place** (WW-88) | Exactly one accepted; the other `HUB_FULL` (return gets the WW-88 full-hub handling). Locks: advisory → ticket → vehicle A → hub vs trip → vehicle B → hub; both end on the hub row, no inversion | R1 | WW-88 |
| K6 | **Completion vs a return of the same vehicle's own hub-mate leaving** (a vehicle leaves South while the completion waits on the hub) | Completion waits, then sees 7/8 and succeeds | R1 | WW-87 |
| K7 | **Relocation start vs trip start of the same vehicle** | Start first: trip start finds the vehicle at no hub (proposal) or with an IN_PROGRESS relocation and is refused. Trip first: start gets `409 VEHICLE_IN_TRIP`, ticket ASSIGNED, no row. Exactly one wins (SC-004). Until WW-87 exists the trip start is a fixture transaction that locks the vehicle row and sets `IN_USE` | R4, R5 | WW-87 |
| K8 | **Relocation start vs booking creation on the same vehicle** | Both lock the vehicle row (ADR 0003). Booking first: start re-reads bookings *after* taking the vehicle lock and is refused `VEHICLE_HAS_BOOKINGS` (Q2, pending). Start first: the booking does not use the vehicle (FR-009, proposal). Also force the booking to commit between the start's booking query and its vehicle lock: the start must still see the booking, which only works if the query runs after the lock in a fresh statement snapshot (READ COMMITTED) | R4 | WW-30 |
| K9 | **Relocation start vs blocking ticket opening** on the same vehicle | Both take the advisory lock first. Ticket first: vehicle MAINTENANCE, start refused `VEHICLE_NOT_RELOCATABLE` (Q5, pending). Start first: the ticket opens, vehicle MAINTENANCE while in transit; completion later keeps MAINTENANCE (FR-012) | R5 | WW-116 |
| K10 | **Completion vs retirement** (WW-91) | Retire takes the vehicle row only; completion advisory → ticket → vehicle → hub. Either order: vehicle placed at South, state RETIRED or AVAILABLE accordingly, no deadlock (Q11 open) | R1, R2 | WW-91 |
| K11 | **Completion vs removal confirmation of a retired vehicle in transit** (WW-91 FR-006a) | Both take the advisory lock. Completion first: then the confirmation removes the vehicle from South (South −1). Confirmation first: refused because the relocation ticket is unresolved (WW-91 Q16, pending, and only if relocation tickets count: WW-91 README F-05). Never: a deallocated vehicle with a transit marker or an unresolved relocation | R3, R4 | WW-91 |
| K12 | **Creation vs creation** of relocations for one vehicle with different routes | One `201`; the other `409 RELOCATION_ALREADY_OPEN` (WW-116 unique index on unresolved tickets). Same route: one `201`, the other `200` with the same ticket | one unresolved relocation per vehicle | WW-116 |
| K13 | **Initial placement vs relocation start** (WW-105 placement of a vehicle that is starting a move) | Placement takes vehicle → hub; start advisory → ticket → vehicle. Start first: placement refused `VEHICLE_NOT_PLACEABLE` (transit guard owned by WW-33, T006a). Placement first: start re-checks origin and may get `ORIGIN_MISMATCH` | R4 | WW-105 |
| K14 | **Deadlock probe**: completions into hub H interleaved with trip ends into H and capacity changes of H, 100 free races with three operation kinds | No `40P01` | R1 | WW-88, WW-23 |

Repetitions: K1–K5, K7, K8 forced in both orders + 100 free races; K6, K9–K13 both orders + 20 free races; K14 100 free races.

## Tenant-isolation cases

Fixture: `Org-A` (hubs North, South) and `Org-B` (hub B-Central), one Available vehicle each at a hub, one relocation each (A: assigned to `carlos.mendes`; B: assigned to `bruno.sousa`). Identities: fleet manager, client manager A, employee A, client manager B, technicians `carlos.mendes` and `bruno.sousa`, admin, no token.

| # | Who | What | Expected |
| --- | --- | --- | --- |
| T1 | no token | create, read, assign, start, complete | 401 |
| T2 | client manager A/B, employee A, admin | create (`POST /api/v1/relocations`) and read (`GET /api/v1/relocations/{id}`) for A's and B's relocations | 403 on both, same body (role check before lookup; never reveals B's ticket exists) |
| T3 | technician | create | 403 |
| T4 | `carlos.mendes` | read / start / complete B's relocation (assigned to `bruno.sousa`) | 404 `TICKET_NOT_FOUND`, same body as an unknown id; history unchanged |
| T5 | fleet manager | relocation of A's vehicle to B's hub (id in the body) | `409 HUB_NOT_IN_VEHICLE_ORGANIZATION`, nothing stored. The fleet manager is cross-organization, so the hub is visible: 409, not 404 (XD-14 404 applies to callers who cannot see the resource) |
| T6 | fleet manager | relocation of A's vehicle with an origin hub of B | `409` (`HUB_NOT_IN_VEHICLE_ORGANIZATION` or `ORIGIN_MISMATCH`; order undefined, README F-02); nothing stored |
| T7 | database as `workwheels_app`, `app.organization` = A | `SELECT * FROM relocation_route` | only A's route |
| T8 | database, no tenant context | `SELECT`, `INSERT` on `relocation_route` | 0 rows; insert refused (fail-closed) |
| T9 | database, scope A | `INSERT` a route with `organization_id` = B | refused by the RLS `WITH CHECK` |
| T10 | database, scope A | `UPDATE relocation_route SET destination_hub_id = …` | refused or 0 rows: the route is immutable (data-model.md); also no B rows reachable |
| T11 | WW-35 transition under scope | the effect hook runs under the caller's scope set before the transaction and never calls `TenantContext.system(...)` inside it (contract fleet-relocation-port.md) | probe asserts `current_setting('app.organization')`/`app.cross_organization` unchanged inside the hook |
| T12 | after a resolved relocation | the vehicle's `organization_id` is unchanged (intra-organization only, ADR 0017) | equal before and after |

Ids appear in the path (ticket id) and in the body (vehicle, origin, destination); T2, T4, T5, T6 cover both.
