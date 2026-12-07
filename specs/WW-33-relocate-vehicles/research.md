> Status: Draft for review, not approved. Prepared 2026-12-07.

# Research: WW-33 — Relocate vehicles between hubs

Engineering research only. Product questions are in [review-questions.md](review-questions.md).

## R1. Where the route lives (proposed, pending review)

- **Decision:** separate table `vehicle_relocation (ticket_id PK/FK, …)` in the maintenance module.
- **Rationale:** WW-116 owns `maintenance_ticket` (PR #84, V9) and is still under review; adding route columns there would redesign its contract and conflict with the open PR. A 1:1 side table keeps the ticket untouched and lets a check (`kind = 'RELOCATION'`) be enforced at insert time by the service.
- **Alternatives rejected:** nullable `origin_hub_id`/`destination_hub_id` columns on `maintenance_ticket` with a `CHECK (kind <> 'RELOCATION' OR … NOT NULL)` (cleaner single row, but edits WW-116's table and V9 semantics); storing the route in `description` (untyped, unqueryable).

## R2. Atomic move and capacity (proposed, pending review)

- **Decision:** one local PostgreSQL transaction; pessimistic locks: relocation row, vehicle row, destination hub row (via WW-105). Same mechanism as ADR 0003 for booking; the Spec §4 trade-off ("critical consistency boundaries … can use local database transactions").
- **Alternatives rejected:** optimistic `@Version` retry on the vehicle only (does not protect hub count against concurrent returns into the same hub); a DB trigger counting hub occupancy (puts the BR11 rule outside the WW-105 owner, contradicts "implemented once"); a saga between modules (no need in a modular monolith).

## R3. Idempotency (proposed, pending review)

- **Decision:** the relocation row is the idempotency key (`completed_at` set once, under `FOR UPDATE`). A completed relocation returns 200 with the same body.
- **Alternatives rejected:** "vehicle already at destination → success" (false positive when another relocation moved it there); client-supplied idempotency key header (the ticket id already identifies the operation).

## R4. Active-trip check (consumed)

- Trips do not exist yet (WW-87/WW-88). The vehicle state `IN_USE` (`fleet/domain/VehicleState.java`) is the fleet projection of an active trip (`InProgress` or `Overdue`, Spec §3.3.2); WW-87 owns the `→ IN_USE` transition on `FleetApi`. The relocation checks `IN_USE` under the vehicle lock at creation and at completion. Under the vehicle lock this cannot interleave with trip start, which must lock the same row (ADR 0003). `RESERVED` handling depends on Q2.
- Until WW-87 exists, tests set `IN_USE` through the fleet test repository (`VehicleEntity` is public for that reason, `VehicleEntity.java:17-19`).

## R5. Reason codes (proposed, pending review)

`RELOCATION_SAME_HUB`, `CROSS_ORGANIZATION`, `ORIGIN_MISMATCH` (Q5), `VEHICLE_IN_TRIP`, `VEHICLE_NOT_RELOCATABLE` (state per Q5/Q2), `RELOCATION_ALREADY_OPEN` (Q6), plus the WW-105 capacity code (consumed; name defined by WW-105, e.g. its BR11 refusal). Codes follow ADR 0016 problem responses.

## R6. Sources checked

Jira WW-33 (evidence view, 2026-12-07); WW-48, WW-116, WW-119 from the neighbours digest; PR #84 diff (head `de0866e`, 2026-12-07); PR #80 branch `origin/WW-107-open-product-decisions-for-i-4` @ `a1670bd` (`i4/vehicle-hub.mmd`, `i4/vehicle-lifecycle.mmd`); ADR 0003, 0010, 0011, 0013, 0017; main code listed in plan.md.
