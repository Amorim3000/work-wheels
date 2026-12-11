> Status: test design, 2026-12-11, independent agent. Derived from the requirements only; nothing implemented or run. Awaits approval of spec.md and plan.md.

# WW-105: concurrency and tenant-isolation test design

All cases are integration tests against real PostgreSQL (Testcontainers, the production image, ADR 0003), connected as the application role (`LOGIN NOSUPERUSER NOBYPASSRLS`, ADR 0016 addendum), with Flyway migrating as the owner. Each test starts by asserting that precondition: `SELECT rolsuper, rolbypassrls FROM pg_roles WHERE rolname = current_user` returns `false, false`. Otherwise RLS is not tested and the test must fail, not pass.

Invariants are always asserted on **persisted rows** after every thread has joined, in a fresh operator-scope transaction (data-model.md):

- **I1 (BR11)**: for every hub, `count(vehicle WHERE current_hub_id = hub.id) <= coalesce(rule_capacity, physical_capacity)`.
- **I2 (BR23)**: for every client organization, `sum(effective capacity) >= count(vehicle WHERE organization_id = org)`.
- **I3**: `current_hub_id` set ⇒ the hub's organization = the vehicle's organization; `organization_id` NULL ⇒ `current_hub_id` NULL.
- **I4**: `0 <= rule_capacity <= physical_capacity`.

## How to make the interleavings deterministic

Two techniques, chosen per case:

1. **Start barrier**: N threads each with their own transaction (`TransactionTemplate`, scope bound before `begin`), released together by a `CountDownLatch`/`CyclicBarrier`. Used for "race" cases; repeated many times on fresh data, because one run proves little.
2. **Held transaction (forced order)**: the capacity-contract methods are `Propagation.MANDATORY`, so the test opens the first transaction itself, calls the method (which takes its locks), and waits on a latch **before commit**. The second thread starts, and the test polls `pg_stat_activity` / `pg_locks` until the second backend shows `wait_event_type = 'Lock'` (timeout 5 s, then fail: "did not block, lock missing"). Then the first commits (or rolls back) and the second finishes. This proves the lock exists and that the second reads state **after** acquiring it. Each forced order is run in both directions.

Every run uses fresh synthetic ids. Per run, record outcomes; across runs, assert the per-run invariant in every single run (no "most runs"). Any `40P01 deadlock_detected` or `40001` fails the test with the stack of both threads (a deadlock means an XD-17 order breach).

## Concurrency cases

### C-1 Last free place (AC6, FR-011, SC-002)

| | |
| --- | --- |
| Racing operations | 2 × `PUT /vehicles/{id}/current-hub` (initial placement) of two different allocated vehicles at the same hub |
| Setup | "Client A", hub "North" physical 5, 4 vehicles parked, vehicles V1, V2 allocated, AVAILABLE, at no hub |
| Locks (XD-17) | each: vehicle row (own) → hub row `FOR UPDATE` inside `HubCapacity.admitVehicle`; the hub row serializes them |
| Interleaving | both lock their own vehicle; both reach the hub lock; the second waits; after the first commits it counts 5 and refuses |
| Expected | exactly one `200`, one `409 HUB_FULL`; persisted count at "North" = 5; the loser still has `current_hub_id` NULL |
| Invariants | I1, I3 |
| Determinism | barrier, 50 runs of 2 threads; plus 1 run of 20 threads (20 vehicles, 1 free place: exactly 1 success, 19 `HUB_FULL`); plus 1 run of 10 threads with 3 free places (exactly 3 successes). Forced-order variant: hold T1 after `admitVehicle`, assert T2 blocks on the hub row |

### C-2 Two capacity decreases on different hubs of one organization (SC-003, XD-17)

| | |
| --- | --- |
| Racing operations | T1 `PUT /hubs/North/capacity` 40 → 30; T2 `PUT /hubs/South/capacity` 30 → 25 |
| Setup | 60 allocated vehicles, none parked (so BR11 cannot interfere); North 40 + South 30 = 70 |
| Arithmetic | alone: T1 → 60 (warning), T2 → 65 (warning). Together: 55 < 60 |
| Locks | each: organization row `FOR UPDATE` → own hub row. Organization row serializes them although the hubs differ |
| Expected | exactly one `200` with `HUB_MARGIN_LOW`, the other `409 HUB_CAPACITY_BELOW_FLEET`; persisted sum ∈ {60, 65}, never 55 |
| Invariants | I2 |
| Determinism | barrier, 50 runs; forced order both directions (hold T1 after its decision, assert T2 blocks on the **organization** row, not only the hub) |

### C-3 Placement racing a capacity decrease on the same hub

| | |
| --- | --- |
| Racing operations | T1 places vehicle V at "North"; T2 lowers "North" physical 5 → 4 |
| Setup | North physical 5 with 4 parked; F small, other hub large so BR23 never interferes |
| Locks | T1: vehicle → hub. T2: organization → hub. Common lock: hub row. No cycle (T2 takes no vehicle lock) |
| Expected | exactly one succeeds. Order T1→T2: count 5, T2 `409 HUB_CAPACITY_BELOW_OCCUPANCY`, physical stays 5. Order T2→T1: physical 4, T1 `409 HUB_FULL`. Never 5 vehicles with capacity 4 |
| Invariants | I1 |
| Determinism | barrier 50 runs, plus forced order both directions |

### C-4 One vehicle placed at two hubs at the same time

| | |
| --- | --- |
| Racing operations | T1 places V at "North"; T2 places V at "South" (same organization, both with room) |
| Locks | both start with V's vehicle row; second waits, then reads `current_hub_id` already set |
| Expected | one `200`; the other `409 VEHICLE_NOT_PLACEABLE` (already at another hub, FR-010); V is at exactly one hub; the other hub's count unchanged |
| Variant | both place V at "North": both `200` (idempotent repeat), count increases by exactly 1 |
| Invariants | I1, I3 |
| Determinism | barrier, 50 runs each variant |

### C-5 Hub registration racing a capacity decrease in the same organization (C read under the lock)

| | |
| --- | --- |
| Racing operations | T1 registers "South" with capacity 10; T2 lowers "North" 60 → 55 |
| Setup | F = 60, only "North" 60 (C = 60) |
| Arithmetic | T2 alone: 55 < 60 refused. After T1: C = 70 → T2 gives 65, accepted with warning |
| Locks | both: organization row first |
| Expected | order T1→T2: both succeed, final C = 65. Order T2→T1: T2 refused, T1 accepted, C = 70. Never C < 60. In the forced order T1→T2, T2 **must** succeed: if it is refused, C was read before the lock (stale read) |
| Invariants | I2 |
| Determinism | forced order both directions; then barrier 30 runs asserting only "final state ∈ {65, 70} and I2" |

### C-6 Duplicate hub name registered twice at the same time

| | |
| --- | --- |
| Racing operations | 2 × `POST /hubs` for "Client A" with names "North" and "north" |
| Locks | organization row (registration); the `UNIQUE (organization_id, lower(name))` index is the backstop |
| Expected | one `201`, one `409 HUB_NAME_TAKEN` (never a `500` from the unique violation); exactly one row |
| Determinism | barrier, 30 runs |

### C-7 Two capacity changes on one hub with the same version

| | |
| --- | --- |
| Racing operations | T1 sets 22, T2 sets 30, both with the same `version` |
| Expected | one `200`, one `409 HUB_VERSION_CONFLICT`; persisted value is the winner's; `version` increased by exactly 1 |
| Determinism | barrier, 30 runs |

### C-8 Rule capacity versus physical capacity on the same hub (I4; `changeRuleCapacity` is implemented in WW-105)

| | |
| --- | --- |
| Racing operations | T1 `HubCapacity.changeRuleCapacity(North, 15)`; T2 `changePhysicalCapacity(North, 12)`. Contract level (WW-23's endpoint does not exist yet) |
| Setup | North physical 20, no rule, empty; F = 0 |
| Locks | both organization → hub |
| Expected | order T1→T2: rule 15, T2 `BELOW_RULE_CAPACITY`. Order T2→T1: physical 12, T1 `RULE_ABOVE_PHYSICAL`. Never rule 15 with physical 12 |
| Invariants | I4 (and the DB CHECK must never be the one that fires: a `23514` check violation reaching the caller is a failure) |
| Determinism | forced order both directions; barrier 30 runs |

### C-9 Allocation admission racing a capacity decrease (contract-level, consumer-owned end-to-end)

| | |
| --- | --- |
| Racing operations | T1 `admitAllocation(A, 10)` then a test-written update allocating 10 vehicles; T2 lowers "North" 50 → 30 |
| Setup | C = 80 (50 + 30), F = 60 |
| Expected | exactly one succeeds; afterwards F ≤ C (I2). The full allocation path is WW-13's test; here only that `admitAllocation` takes the organization lock before reading F and C |
| Determinism | forced order both directions |

### C-10 Lock-order watch (deadlock detection)

Mixed load for 30 seconds on one organization with 3 hubs: random placements (C-1/C-4 shapes), capacity changes (C-2/C-3), registrations (C-5), rule changes (C-8). Assert: no `40P01`, I1–I4 after the run. This does not prove deadlock freedom (XD-17 says so); it catches an order breach among WW-105's own operations.

### Contract checks that are not races

- Every `HubCapacity` method called without a transaction throws `IllegalTransactionStateException` (`Propagation.MANDATORY`, FR-013) and writes nothing.
- A `HubCapacity` method never switches to `TenantContext.system(...)`: called under a "Client B" scope it cannot see "Client A" rows (see I-3).
- A refused decision followed by a caller exception rolls back the caller's whole transaction (capacity-check.md §5.2): no partial write.

### Not designed here (consumer-owned, per test-strategy.md)

Return racing a capacity decrease and concurrent returns (WW-88), trip start clearing the hub (WW-87), relocation completion at a full destination (WW-33), allocation end-to-end (WW-13), rule capacity through its endpoint (WW-23).

## Tenant-isolation cases

Fixture for all: client organizations A and B, one hub each ("North" of A, "Harbour" of B), one allocated vehicle each, plus one unallocated vehicle. Real PostgreSQL; application role without BYPASSRLS (asserted).

### I-1 Repository with RLS (ENABLE + FORCE on `hub`)

| Scope bound before the transaction | Unfiltered `findAll()` | `findById(North)` | Native `SELECT * FROM hub` | Insert a hub row for A |
| --- | --- | --- | --- | --- |
| none | empty | empty | 0 rows | refused by policy |
| organization A | North only | North | North only | accepted |
| organization B | Harbour only | **empty** | Harbour only | refused by policy (WITH CHECK) |
| cross-organization (operator) | both | North | both | accepted |

Plus: scope A, then scope B on the same pooled connection (pool size 1): the second transaction sees no A rows (transaction-local setting).

### I-2 Negative control

In a throwaway schema/database copy, drop the `hub` policy (or `NO FORCE` while connected as owner) and rerun the scope-B row of I-1: the test must now fail. Shows the test detects a missing policy rather than passing vacuously.

### I-3 Capacity contract and hub query under another organization's scope (the AC5 "404" path)

Under scope B, with A's hub id:

| Call | Expected |
| --- | --- |
| `Hubs.find(North)` | `Optional.empty()` |
| `Hubs.list(null)` and `Hubs.list(A)` | no A hub |
| `HubCapacity.admitVehicle(North, B)` | `HUB_NOT_FOUND` |
| `HubCapacity.changePhysicalCapacity(North, 20)` | `HUB_NOT_FOUND`, North unchanged |
| `HubCapacity.changeRuleCapacity(North, 5)` | `HUB_NOT_FOUND`, North unchanged |
| `HubOccupancy.vehiclesAt([North])` | 0 or absent, never A's real count |
| `VehicleHubs.placeFromOperatorLocation(vehicleB, North)` | `HUB_NOT_FOUND` (mapped to 404) |

Each outcome is compared with the same call on a random UUID: identical outcome.

### I-4 HTTP role × organization matrix (XD-14: 401 unauthenticated, 403 role, 404 unknown or other tenant)

Hub of A = "North", vehicle of B = `vB`, vehicle of A = `vA`.

| Caller | `GET /hubs` | `GET /hubs/{North}` | `POST /hubs` (org A) | `PUT /hubs/{North}/capacity` | `PUT /vehicles/{vA}/current-hub` → North |
| --- | --- | --- | --- | --- | --- |
| anonymous | 401 | 401 | 401 | 401 | 401 |
| FLEET_MANAGER | 200, both orgs | 200 | 201 | 200 | 200 |
| TECHNICIAN | 200, both orgs | 200 | 403 | 403 | 403 |
| CLIENT_MANAGER of A | 200, A only | 200 | 403 | 403 | 403 |
| EMPLOYEE of A | 200, A only | 200 | 403 | 403 | 403 |
| CLIENT_MANAGER of B | 200, no A hub | **404 `HUB_NOT_FOUND`** | 403 | 403 (see finding F-01) | 403 |
| EMPLOYEE of B | 200, no A hub | **404** | 403 | 403 | 403 |
| ADMIN only | 403 | 403 | 403 | 403 | 403 |
| FLEET_MANAGER + ADMIN (multi-role fixture) | as FLEET_MANAGER | as FLEET_MANAGER | 201 | 200 | 200 |

For every 403 and 404: the body for A's real id equals the body for a random UUID apart from `instance`, and does not contain "North", A's id or capacity values.

### I-5 Ids in the body

| Case | Expected | Source |
| --- | --- | --- |
| FLEET_MANAGER places B's vehicle `vB` at A's hub | `409 VEHICLE_NOT_PLACEABLE`; nothing written; I3 | FR-016, vehicle-current-hub.md §2 |
| FLEET_MANAGER places an unallocated vehicle | `409 VEHICLE_NOT_PLACEABLE` | FR-016 |
| FLEET_MANAGER places at a random hub id | `404 HUB_NOT_FOUND` | XD-14 |
| `POST /hubs` with an unknown `organizationId` | `422`, `fields.organizationId` (AC4 exception, pending PO alignment to 404) | hubs-rest-api.md note |
| `POST /hubs` with the operator organization's id | `422`, `fields.organizationId` (not a CLIENT) | hubs-rest-api.md field rules |

Client roles never reach body ids on these routes (403 first).

### I-6 Database backstops for I3

As the application role in operator scope, direct SQL: setting `vB.current_hub_id = North` → foreign-key violation (composite FK `(current_hub_id, organization_id)`); setting `current_hub_id` on the unallocated vehicle → CHECK violation. These prove the constraint, not the API.

### I-7 Telemetry thread

Telemetry ingestion runs under `TenantContext.system(...)`. A message with `hub_id = "hub-001"` for `vA` leaves `current_hub_id` unchanged (FR-017), and no hub row is created or read by ingestion.
