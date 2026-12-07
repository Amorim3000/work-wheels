> Status: Draft for review, not approved. Prepared 2026-12-07.

# Research: WW-105 — Register hubs and their capacity

Everything here is an engineering proposal, pending review, unless it cites an approved source. Product questions are not answered here; they are in [review-questions.md](review-questions.md).

## R1. F12 — which module enforces the capacity check atomically

**Context.** BR11 "Enforcement module decided in I3 (audit F12)"; Product Spec §3.2.4 "Capacity must be checked atomically; the implementation owner and locking design are engineering decisions (F12)"; ADR 0011 "Which module enforces capacity is chosen in I3 (audit F12)"; Jira WW-105 "Which module enforces the check atomically is engineering decision F12: decide in the plan and record it. Lock the hub row for the check."

**Constraints from approved sources.**
- Spec Table 4.4: `organization` owns hubs and may depend only on `iam`; `fleet` owns vehicles and may depend on `organization`; `booking` may depend on fleet and organization; `maintenance` (relocation) on fleet, booking and organization.
- D-05 (tier b): the count is the number of vehicles whose current hub is the hub; fleet stores `currentHub`.
- ADR 0003: correctness from the database, no distributed locks; booking locks the department row, booking and relocation lock the vehicle row.
- ADR 0001: one module per area, only `api` packages across modules, one-way dependencies.
- Jira: "Lock the hub row for the check."

**The tension.** The rule (capacities, A) is organization data; the count (vehicles at a hub, vehicles allocated) is fleet data. Organization cannot import fleet.

### Option A — organization enforces; fleet supplies counts through a port declared in `organization.api` (recommended)

- `organization.api.HubCapacity` holds the only implementation of BR11/BR23 (a pure `CapacityRule` in the organization domain plus an application service that locks rows).
- `organization.api.HubOccupancy` is an interface declared by organization and implemented by fleet (dependency inversion). Compile-time dependency stays fleet → organization.api.
- Fleet's placement (`placeAtHub`) locks the vehicle row, calls `HubCapacity.admitVehicle` (which locks the hub row and counts through `HubOccupancy`), then writes `current_hub_id`, all in one transaction.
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

**Recommendation (pending review):** Option A, with the same-organization composite foreign key as a database backstop for the tenant invariant (R3). Record the chosen option in the plan and, if the team agrees, as an ADR 0011 addendum (the team decides; this story does not edit ADRs).

## R2. Lock order and deadlock freedom (supports PR #80 review point 3, tier c)

One global order, proposed: **organization → department → vehicles (ascending id) → hubs (ascending id)**.

| Operation (story) | Locks, in order |
| --- | --- |
| Booking (WW-30, ADR 0003) | department → vehicle |
| Allocation (WW-13) | organization → vehicle |
| Capacity change / hub registration (WW-105), client rule (WW-23) | organization → hub |
| Initial placement (WW-105), return (WW-88), relocation completion (WW-33) | vehicle → hub |
| Trip start (WW-87), relocation start (WW-33) | vehicle only (count decreases) |

No operation takes a lock that precedes one it already holds, so the wait-for graph has no cycle. Why vehicle before hub (not hub before vehicle): ADR 0003 already locks the vehicle first in booking and relocation, and returns must lock the trip's vehicle to validate its state before they know the hub is needed.

Why the count is accurate under READ COMMITTED: every operation that increases a hub's count holds that hub's row lock while it counts and writes, so a second one waiting on the lock reads after the first commits. Decreases without the lock only make the next check stricter. Every BR23 change holds the organization lock.

PostgreSQL still detects any unforeseen deadlock and aborts one transaction; the losing request must surface a retryable error, never a partial write.

## R3. Same-organization placement and row-level security

- If a vehicle allocated to organization B (or an unallocated one) could sit at a hub of A, then (1) the count under A's client scope would miss it through row-level security on `vehicle` (V7 policy filters by `organization_id`), letting the hub exceed its capacity, and (2) D-07's guarantee would fail, because places counted for A's fleet would be taken by others.
- Proposed invariant (needs PO confirmation, RQ-04): `current_hub_id` set ⇒ the hub belongs to the vehicle's organization; unallocated ⇒ no current hub. Database: composite FK `(current_hub_id, organization_id) REFERENCES hub (id, organization_id)` (needs `UNIQUE (id, organization_id)` on hub) and `CHECK (current_hub_id IS NULL OR organization_id IS NOT NULL)`. With MATCH SIMPLE a NULL `organization_id` would skip the FK, hence the CHECK.
- Consequence for WW-13 (flag): re-allocating a vehicle that is parked at a hub requires clearing or moving its current hub first.
- Cross-module foreign key: `vehicle` (fleet) references `hub` (organization). The schema already shares one database; V1 has no FK from `vehicle.organization_id` to `organization`. Trade-off recorded; alternative is an application-only check.

## R4. Hub table and row-level security

- New table `hub` with `organization_id NOT NULL`, `ENABLE` + `FORCE ROW LEVEL SECURITY` and the V7 policy shape (cross-organization setting or matching `organization_id`). Fail-closed with no scope. Two-organization test as in `TenantIsolationIT`.
- Flyway: **next free version at merge time (V9 is taken by PR #84)**. Never hard-coded.

## R5. Margin arithmetic and the parameter A

- Product-baseline: A = 0.75, per organization, warning only. Compare `4 × allocated > 3 × sum` (A as the exact fraction 3/4) to avoid 0.75 × 79 = 59.25 rounding questions. If A is stored, store it as `numeric(3,2)` and compare in `BigDecimal`.
- Inconsistency: Table 3.1 says A is a per-organization rule, but WW-23 (rules of use) does not list it, and no story configures it. Proposal: read A from a per-organization setting that defaults to 0.75 and has no write path in WW-105 (RQ-07).

## R6. Seed (WW-77 loader) — current code and the change

Current code:
- `SyntheticDataset.java:23` `HUBS = List.of("hub-001", …, "hub-004")`; each vehicle carries attribute `hub_id` (`SyntheticDataset.java:82-87`); the class comment says "Hubs have no table yet (no hub domain exists)" (`:12-13`).
- `SyntheticDataLoader` lives in `organization` and imports `fleet.api.FleetApi` (`SyntheticDataLoader.java:12`): an organization → fleet dependency, the opposite of Table 4.4. Option A adds fleet → organization.api; together they make a package cycle (not caught by `ArchitectureTest`, which only guards fleet internals). Proposal: move the loader out of `organization` (for example a small `seed` package at application level) in this story, pending review.
- Vehicles are registered inactive (`Vehicle.register`, `Vehicle.java:56-64`); `registerIfAbsent` refuses an existing vehicle whose attributes differ (`VehicleService.java:79-84`). Dropping `hub_id` therefore makes the loader fail on every database already seeded by WW-77 (staging). Setting `active` and `currentHub` on existing rows would overwrite seeded rows, which the loader forbids by design (`SyntheticDataLoader.java` class comment). The manifest checksum (`manifest()`) changes too.
- Seed 77 allocation, computed with `java.util.Random(77)` (cross-checked in jshell): Hospital da Ria 48 vehicles, Universidade de Aveiro 29, unallocated 23.

Proposal (synthetic values, pending review; they are fixtures, not product decisions):

| Hub (fictitious) | Organization | Physical capacity | Placed vehicles |
| --- | --- | --- | --- |
| Hospital — Main Entrance | Hospital da Ria | 40 | 24 |
| Hospital — Outpatient Wing | Hospital da Ria | 30 | 24 |
| Campus — North | Universidade de Aveiro | 25 | 15 |
| Campus — South | Universidade de Aveiro | 20 | 14 |

- Hospital: sum 70 ≥ 48 and 0.75 × 70 = 52.5 ≥ 48 (no warning). University: sum 45 ≥ 29 and 33.75 ≥ 29 (no warning). Every hub below capacity, so demo returns have room.
- The 23 unallocated vehicles stay at the operator's location (no current hub) and inactive.
- Placed vehicles are set active through a seed-only system path (for example an extended `FleetApi.registerIfAbsent(…, currentHubId, active)`), not a product activation operation (WW-91). Flag: PR #84 also changes `FleetApi`.
- Hub ids fixed UUIDs, like organizations and departments, so the loader stays idempotent and fails closed on mismatching content.
- Transition for already-seeded databases: RQ-10 (options: a new profile name `synthetic-inventory-100-hubs` loaded only into a reset database; or a one-off, guarded upgrade that only touches rows still equal to the old seed). Recommendation: new profile on a reset staging database, since staging data is synthetic.
- Hub names must be fictitious (WW-77 plan: "no real institution brands"); the organization names already in the seed are kept as they are.

## R7. Telemetry `hub_id`

The simulator publishes `"hub_id": "hub-001"` (`app/simulator/simulator.py:51`) and telemetry stores it in `vehicle_telemetry_state.hub_id`. These strings do not match hub UUIDs. Proposal: keep telemetry's value as an observation only; `currentHub` changes only through fleet operations. Mapping simulator labels to real hubs is not in scope (review-questions.md, Notes).

## R8. Testing approach

- Unit (pure): `CapacityRule` boundary table; `Hub` validation.
- Integration (Testcontainers, PostgreSQL production image, application role under RLS): repositories, two-tenant isolation, lock behaviour, concurrency with real parallel transactions (`ExecutorService` + `CountDownLatch`), migrations.
- Cucumber: AC1–AC6 scenarios through the API.
- Playwright + axe: operator hub page.
- No k6 here: no SLO targets hubs directly (SLO2 is WW-29's search).
