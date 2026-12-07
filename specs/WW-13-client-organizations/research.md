> Status: Draft for review, not approved. Prepared 2026-12-07.

# WW-13 — Research

Engineering findings behind plan.md. Product questions are in [review-questions.md](review-questions.md), not here.

## R1 — How "unallocated" is represented today

- **Decision (as found):** `vehicle.organization_id IS NULL`. Nothing to migrate.
- **Evidence:** V1__vehicle.sql:1 ("organization_id is the allocation (US01) and is independent of state"), :7 (nullable, no FK); V7__tenant_row_level_security.sql:7 ("NULL for unallocated vehicles: only operator scope sees them"); fleet/domain/Vehicle.java:35 (new vehicles unallocated); organization/SyntheticDataset.java:73-77 (null = "operator pool"). The operator organization (V4__operator_organization.sql:4) is never a vehicle's organization.
- **Alternative rejected:** allocating the pool to the operator organization. It would make the operator a tenant of its own vehicles, conflict with V7's comment and the seed, and with D-05 ("operator's location" is a place, not an allocation).

## R2 — Where allocation lives

- **Proposed:** fleet owns the vehicle row and the update (ADR 0001; Spec Table 4.4 "fleet owns vehicles"); organization orchestrates because it owns organizations and (via WW-105) hubs and BR23. The orchestrator calls `fleet.api` only.
- **Alternative:** organization updates `vehicle` with JdbcClient (as the seed loader writes organizations directly). Rejected: crosses the module boundary on another module's table.

## R3 — Locking strategy for "never the same vehicle twice"

- **Proposed:** `FOR UPDATE SKIP LOCKED` pick + conditional `UPDATE … WHERE organization_id IS NULL` with `version = version + 1`, all-or-nothing on row count. Correctness comes from the database (ADR 0003).
- **Alternatives:** (a) plain `FOR UPDATE` without SKIP LOCKED: no false shortages, allocations serialize; acceptable for a rare operator action. (b) optimistic only (`@Version` retries): retries under contention, more code. (c) advisory lock: not used anywhere in the codebase; rejected.
- **Available count on shortage:** a second `SELECT count(*)` without SKIP LOCKED inside the same transaction gives the eligible total at that moment (rows locked by another in-flight allocation still count, because they may be released). Documented as a snapshot, not a promise.

## R4 — BR23 coupling (F12)

- WW-105 owns the check and the lock (F12). WW-13 needs from it: a call that, inside the caller's transaction, takes the agreed lock and checks "sum of effective capacities ≥ allocated vehicles (after the change)", returning ok / ok-with-warning / refused. WW-13 does not define its shape; it cites "per WW-105 plan".
- WW-13 needs the allocated count per organization; either WW-105's check counts it via `fleet.api` or WW-13 passes it. To agree with WW-105.

## R5 — First client administrator

- The existing flow already covers it: `FLEET_MANAGER` → `CLIENT_MANAGER` invitation into the client organization's default department (InvitationService.java:203, 243-257), with Authentik compensation on rollback. The Fleet area already shows the form (Areas.tsx:205). Recommendation (RQ-4 A): no backend change, only UI preselection of the new organization.

## R6 — Lost update with vehicle edits

- `PostgresVehicleRepository.update` loads the entity, copies `organizationId` from the domain object built from an earlier read (PostgresVehicleRepository.java:47-56, 86) and relies on `@Version` (VehicleEntity.java:33). A bulk SQL update that does not bump `version` lets a concurrent edit restore NULL. Hence the version bump in the plan and a regression IT.
