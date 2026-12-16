> Status: Draft — review consolidated 2026-12-07; not approved.

# Research: WW-105 — Register hubs and their capacity

Engineering research behind the plan. Each conclusion carries its provenance; cross-story items cite the register (XD-nn). Product questions and their outcomes are in [review-questions.md](review-questions.md).

## R1. F12 — which module enforces the capacity check atomically

**Context.** BR11 "Enforcement module decided in I3 (audit F12)"; Product Spec §3.2.4 "Capacity must be checked atomically; the implementation owner and locking design are engineering decisions (F12)"; ADR 0011 "Which module enforces capacity is chosen in I3 (audit F12)"; Jira WW-105 "Which module enforces the check atomically is engineering decision F12: decide in the plan and record it. Lock the hub row for the check."

**Constraints from approved sources.**
- Spec Table 4.4: `organization` owns hubs and may depend only on `iam`; `fleet` owns vehicles and may depend on `organization`; `booking` may depend on fleet and organization; `maintenance` (relocation) on fleet, booking and organization.
- D-05 (PO decision recorded in WW-107, PR #80 not merged yet): the count is the number of vehicles whose current hub is the hub; fleet stores `currentHub`.
- ADR 0003: correctness from the database, no distributed locks; booking locks the department row, booking and relocation lock the vehicle row.
- ADR 0001: one module per area, only `api` packages across modules, one-way dependencies.
- Jira: "Lock the hub row for the check."

**The tension.** The rule (capacities, A) is organization data; the count (vehicles at a hub, vehicles allocated) is fleet data. Organization cannot import fleet.

### Option A — organization enforces; fleet supplies counts through a port declared in `organization.api` (recommended)

- `organization.api.HubCapacity` holds the only implementation of BR11/BR23 (a pure `CapacityRule` in the organization domain plus an application service that locks rows).
- `organization.api.HubOccupancy` is an interface declared by organization and implemented by fleet (dependency inversion). Compile-time dependency stays fleet → organization.api.
- Each fleet operation that adds a vehicle to a hub (initial placement, return, relocation completion; shared primitive `assignHub`) locks the vehicle row, calls `HubCapacity.admitVehicle` (which locks the hub row and counts through `HubOccupancy`), then writes `current_hub_id`, all in one transaction.
- Pros: one owner of the rule and the lock (Jira "implemented once"); one source of truth for the count (the `vehicle` table, no counter to drift); fits Table 4.4; consumers in booking and maintenance call fleet.api / organization.api as their dependencies already allow.
- Cons: a runtime call-back fleet → organization → fleet within one transaction (acceptable in a monolith; must be documented); the count query costs one indexed `count(*)` per check.

### Option B — fleet enforces

- `organization.api` exposes `lockHub(hubId)` returning effective capacity under `FOR UPDATE`; fleet counts its vehicles and decides BR11.
- BR23 capacity changes are initiated in organization (operator, WW-23 client rule) and still need fleet's counts, so organization needs the port anyway, and the rule ends up split across two modules.
- Rejected: contradicts "implemented once" and still needs option A's port.

### Option C — stored counters with a database check

- `hub.current_count` and `organization.allocated_vehicles` columns, updated in the same transaction as every vehicle change (by organization.api `reservePlace/releasePlace`, or by a database trigger on `vehicle`), with `CHECK (current_count <= capacity)`.
- Pros: the per-hub limit becomes a database constraint (like ADR 0003's exclusion constraint); the hub query needs no port.
- Cons: two sources of truth; every story that changes `current_hub_id` (WW-87, WW-88, WW-33, WW-13, WW-91) must keep the counter right, or a trigger hides cross-module logic in SQL; drift is silent until a check fails. BR23 still needs an application check (a CHECK cannot span rows).
- Kept as the fallback if review prefers a database backstop; the public contracts (`Hubs`, `HubCapacity`) do not change.

**Outcome (Engineering recommendation, report D-WW105-15, XD-01):** Option A, with the same-organization composite foreign key as a database backstop for the tenant invariant (R3). Record the chosen option in the plan and, if the team agrees, as an ADR 0011 addendum (the team decides; this story does not edit ADRs).

## R2. Lock order (XD-17)

The global order is fixed by the register (Engineering recommendation; Developer contract with the owners of WW-13, WW-23, WW-30, WW-31, WW-33, WW-87, WW-88):

`account → membership → organization → department → ticket → booking → trip → vehicle → hub`, rows of one type by ascending id.

The first draft's order (organization → department → vehicles → hubs) is a subset of it; the report's order lacked the ticket, booking and trip rows; both are superseded. Per-operation table: [contracts/capacity-check.md §5](contracts/capacity-check.md).

Why vehicle before hub: ADR 0003 already locks the vehicle first in booking and relocation, and returns lock the trip's vehicle to validate its state before they know the hub.

Why the count is accurate under READ COMMITTED: every operation that increases a hub's occupancy holds that hub's row lock while it counts and writes, so a second one waiting on the lock reads after the first commits. Decreases without the lock only make the next check stricter. Every change to `C` or `F` holds the organization lock.

No document proves deadlock freedom; the planned concurrency tests check it per operation. PostgreSQL aborts any unforeseen deadlock; the loser surfaces a retryable error and writes nothing.

## R3. Same-organization placement and row-level security

- If a vehicle allocated to organization B (or an unallocated one) could sit at a hub of A, then (1) the count under A's client scope would miss it through row-level security on `vehicle` (V7 policy filters by `organization_id`), letting the hub exceed its capacity, and (2) D-07's guarantee would fail, because places counted for A's fleet would be taken by others.
- Invariant (Reviewer decision, report D-WW105-08, XD-13): `current_hub_id` set ⇒ the hub belongs to the vehicle's organization; unallocated ⇒ no current hub. Database: composite FK `(current_hub_id, organization_id) REFERENCES hub (id, organization_id)` (needs `UNIQUE (id, organization_id)` on hub) and `CHECK (current_hub_id IS NULL OR organization_id IS NOT NULL)`. With MATCH SIMPLE a NULL `organization_id` would skip the FK, hence the CHECK.
- Consequence for WW-13 (flag): re-allocating a vehicle that is parked at a hub requires clearing or moving its current hub first.
- Cross-module foreign key: `vehicle` (fleet) references `hub` (organization). The schema already shares one database; V1 has no FK from `vehicle.organization_id` to `organization`. Trade-off recorded; alternative is an application-only check.

## R4. Hub table and row-level security

- New table `hub` with `organization_id NOT NULL`, `ENABLE` + `FORCE ROW LEVEL SECURITY` and the V7 policy shape (cross-organization setting or matching `organization_id`). Fail-closed with no scope. Two-organization test as in `TenantIsolationIT`.
- Flyway: next free version at rebase time (XD-20). Never hard-coded.

## R5. Margin arithmetic and the parameter A

- Product-baseline: A = 0.75, per organization, warning only. Compare `4 × allocated > 3 × sum` (A as the exact fraction 3/4) to avoid 0.75 × 79 = 59.25 rounding questions. If A is stored, store it as `numeric(3,2)` and compare in `BigDecimal`.
- Outcome (Reviewer decision, report D-WW105-06): `organization.hub_margin numeric(3,2)` default 0.75, no write path in WW-105; a later configuration can be coordinated with WW-23. Compare in integers (`F × 100 > hub_margin × 100 × C`).

## R6. Seed (WW-77 loader) — current code and the change

Current code:
- `SyntheticDataset.java:23` `HUBS = List.of("hub-001", …, "hub-004")`; each vehicle carries attribute `hub_id` (`SyntheticDataset.java:82-87`); the class comment says "Hubs have no table yet (no hub domain exists)" (`:12-13`).
- `SyntheticDataLoader` lives in `organization` and imports `fleet.api.FleetApi` (`SyntheticDataLoader.java:12`): an organization → fleet dependency, the opposite of Table 4.4. Option A adds fleet → organization.api; together they make a package cycle (not caught by `ArchitectureTest`, which only guards fleet internals). Outcome (Engineering recommendation, XD-16): move the loader to an application-level composition package in this story and add the ArchUnit rule.
- Vehicles are registered inactive (`Vehicle.register`, `Vehicle.java:56-64`); `registerIfAbsent` refuses an existing vehicle whose attributes differ (`VehicleService.java:79-84`). Dropping `hub_id` therefore makes the loader fail on every database already seeded by WW-77 (staging). Setting `active` and `currentHub` on existing rows would overwrite seeded rows, which the loader forbids by design (`SyntheticDataLoader.java` class comment). The manifest checksum (`manifest()`) changes too.
- Seed 77 allocation, computed with `java.util.Random(77)` (cross-checked in jshell): Hospital da Ria 48 vehicles, Universidade de Aveiro 29, unallocated 23.

Seed layout (Engineering recommendation, report D-WW105-19; synthetic fixtures, not product decisions):

| Hub (fictitious) | Organization | Physical capacity | Placed vehicles |
| --- | --- | --- | --- |
| Hospital — Main Entrance | Hospital da Ria | 40 | 24 |
| Hospital — Outpatient Wing | Hospital da Ria | 30 | 24 |
| Campus — North | Universidade de Aveiro | 25 | 15 |
| Campus — South | Universidade de Aveiro | 20 | 14 |

- Hospital: sum 70 ≥ 48 and 0.75 × 70 = 52.5 ≥ 48 (no warning). University: sum 45 ≥ 29 and 33.75 ≥ 29 (no warning). Every hub below capacity, so demo returns have room.
- The 23 unallocated vehicles stay at the operator's location (no current hub) and inactive.
- Placed vehicles are set active through a seed-only internal path (for example an extended `registerIfAbsent(…, currentHubId, active)`), never an HTTP operation and not a product activation (WW-91; Reviewer decision, report D-WW105-21). PR #84 also changes `FleetApi`: rebase and keep its changes.
- Hub ids fixed UUIDs, like organizations and departments, so the loader stays idempotent and fails closed on mismatching content.
- Transition for already-seeded databases (Engineering recommendation, report D-WW105-20): a new profile (for example `synthetic-inventory-100-hubs`) loaded only into a fresh or explicitly prepared database. No automatic deletion, no overwriting user changes, no reset of a shared environment without authorization, no weakening of the loader's fail-closed checks. The new profile creates hubs before placing vehicles, so BR23 holds at every step.
- The 100-vehicle seed is not the benchmark workload (60 vehicles, 10 000 historical bookings for the SLOs); those workloads are documented separately (ADR 0017).
- Hub names must be fictitious (WW-77 plan: "no real institution brands"); the organization names already in the seed are kept as they are.

## R7. Telemetry `hub_id`

The simulator publishes `"hub_id": "hub-001"` (`app/simulator/simulator.py:51`) and telemetry stores it in `vehicle_telemetry_state.hub_id`. These strings do not match hub UUIDs. Outcome (Engineering recommendation, XD-13): telemetry's value stays an observation; `currentHub` changes only through fleet operations. No maps, geofencing or automatic parking detection.

## R8. Testing approach

- Unit (pure): `CapacityRule` boundary table; `Hub` validation.
- Integration (Testcontainers, PostgreSQL production image, application role under RLS): repositories, two-tenant isolation, lock behaviour, concurrency with real parallel transactions (`ExecutorService` + `CountDownLatch`), migrations.
- Cucumber: AC1–AC6 scenarios through the API.
- Playwright + axe: operator hub page.
- No k6 here: no SLO targets hubs directly (SLO2 is WW-29's search).

## R9. Which data is below BR23 today (evidence for XD-04)

Checked on the branch base (origin/main @ cf86b0f), 2026-12-07:

- Migrations V1–V8 insert only the operator organization and its departments (V4) and default departments (V8); none inserts or allocates a vehicle.
- No product endpoint allocates vehicles: `POST /api/v1/vehicles` registers vehicles unallocated (`VehicleController.register` passes no organization); allocation (WW-13) is not implemented.
- The only code path that writes `vehicle.organization_id` is `registerIfAbsent` (`VehicleService.java:61-85`), called only by `SyntheticDataLoader` (`@ConditionalOnProperty work-wheels.seed.synthetic.enabled`, env `WW_SYNTHETIC_DATA_ENABLED`, default `false`; `app/deploy.env.example` sets it `true`, `app/compose.yml` does not). `DevSeeder` creates organizations and personas, no vehicles.
- So the affected data is exactly: databases loaded with profile `synthetic-inventory-100` (staging/demo deployments that opted in). There: Hospital da Ria 48 and Universidade de Aveiro 29 allocated vehicles, no hubs; the operator organization has none.
- Integration tests build their own data per test and are not affected.

Consequence: if those databases are loaded with the new seed profile (R6) on a fresh or prepared database, no persisted environment needs an exception to BR23. XD-04 then only matters if the team wants to keep an existing seeded staging database.

## R10. Hub location and coordinates

- Readable location (free text) plus latitude and longitude (decimal degrees). Coordinates mandatory: Developer contract with WW-88 (nearest hub with free capacity, BR24); not a PO requirement in the Product Specification (report D-WW105-13).
- Straight-line distance, no external maps API; deterministic tie-break (name, then id) proposed to WW-88.
- Name unique per organization case-insensitively; capacity ≥ 1, no product maximum. Engineering recommendation.
