> Status: Draft — review consolidated 2026-12-07; not approved.

# WW-91 — Data model

**Proposed, pending review.** Migrations are named by purpose and order; each takes the next free Flyway number at rebase time (XD-20). origin/main has V1–V8; PR #84 (WW-116, open) takes the next one.

## Vehicle (existing, unchanged schema)

`vehicle(id, identifier, type, state, organization_id, version, active)`:
- the table is from `V1__vehicle.sql`;
- `active` and the case-insensitive identifier index are from `V5__vehicle_active_and_identifier_key.sql`;
- RLS is from `V7__tenant_row_level_security.sql`.

`current_hub` arrives with WW-105 (D-05, XD-13). WW-91 adds no column. Retirement never changes `organization_id` or `current_hub`; the removal confirmation (FR-006a, XD-12 PO decision) sets both to null in one `UPDATE`, which keeps the WW-105 same-organization invariant (an unallocated vehicle has no current hub).

### Operation rules (domain, `Vehicle`)

Check order for every operation: validation → retired → stale version → no-op (idempotent repeat) → state guard. Provenance per cell: Official requirement (Figure 3.3, AC2, AC4) unless marked P1/B, P2/A or Q10 (Reviewer decision).

| Current state | active | activate | deactivate | retire |
| --- | --- | --- | --- | --- |
| AVAILABLE | false | → active=true | no-op, 200 (Q10) | → RETIRED, active=false; C2 `RETIRED` |
| AVAILABLE | true | no-op, 200 (Q10) | → active=false; C2 `DEACTIVATED` | → RETIRED, active=false; C2 `RETIRED` |
| RESERVED | false | → active=true | no-op, 200 (Q10) | **refused**, `currentState=RESERVED` |
| RESERVED | true | no-op, 200 (Q10) | → active=false; C2 `DEACTIVATED` (P2/A) | **refused**, `currentState=RESERVED` |
| IN_USE | false | → active=true, stays IN_USE | no-op, 200 (Q10; check order: the no-op comes before the state guard) | **refused** (AC4) |
| IN_USE | true | no-op, 200 (Q10) | **refused**, `currentState=IN_USE` (P1/B) | **refused**, `currentState=IN_USE` (AC4) |
| MAINTENANCE | false | → active=true, **stays MAINTENANCE** (AC2) | no-op, 200 (Q10) | → RETIRED, active=false; C2 `RETIRED` |
| MAINTENANCE | true | no-op, 200 (Q10) | → active=false, stays MAINTENANCE; C2 `DEACTIVATED` | → RETIRED, active=false; C2 `RETIRED` |
| RETIRED | false | **refused**, `currentState=RETIRED` | **refused** (not a no-op) | **refused** |
| RETIRED | true | unreachable after this story (retire always clears the flag); if met in old data, treated as RETIRED: every operation refused | | |

Notes:
- IN_USE + inactive should be unreachable: a trip never starts on an inactive vehicle (FR-012, WW-87 trip-start check). It stays in the table so the decision-table test covers it.
- RESERVED + inactive is reachable: a kept booking (P3/A) on a deactivated vehicle whose window opens without a successful swap (FR-005).
- Retire is the only WW-91 operation that changes `state`.
- C2 is published after commit for every effective deactivation and retirement, never for a no-op or a refusal.

## Vehicle lifecycle change (new)

| Column | Type | Notes |
| --- | --- | --- |
| `id` | uuid PK | |
| `vehicle_id` | uuid NOT NULL, FK `vehicle(id)` | No cascade delete (vehicles are never deleted) |
| `vehicle_version` | bigint NOT NULL | Vehicle version after the change; deterministic order; UNIQUE (`vehicle_id`, `vehicle_version`); also the C2 transition id |
| `organization_id` | uuid NULL | Organization at the time of the change; drives RLS. DEALLOCATED stores the organization the vehicle leaves (not null), so the old organization keeps seeing the row and WW-90 can close its period (test-design finding F-03) |
| `changed_at` | timestamptz NOT NULL | From the injected `Clock` |
| `actor_kind` | varchar(8) NOT NULL, CHECK IN ('USER','SYSTEM') | |
| `actor_subject` | varchar(255) NULL | OIDC subject when USER; CHECK (actor_kind <> 'USER' OR actor_subject IS NOT NULL) |
| `ticket_id` | uuid NULL | Ticket behind `BLOCKING_FAULT` / `MAINTENANCE_RELEASED` |
| `cause` | varchar(32) NOT NULL | ACTIVATE, DEACTIVATE, RETIRE, REGISTER, BASELINE, ALLOCATED (organization change, written by WW-91 inside WW-13's allocation), or the cause from other stories (e.g. BLOCKING_FAULT, TRIP_START, BOOKING_REASSIGNED) |
| `from_state` / `to_state` | varchar(32) | Same CHECK set as `vehicle.state`; `from_state` NULL only for REGISTER/BASELINE |
| `from_active` / `to_active` | boolean | `from_active` NULL only for REGISTER/BASELINE |

Provenance: field list Reviewer decision (review report §6, Q11); column types Engineering recommendation.

**Constraints and indexes**
- CHECK: the row is a real change, `from_state IS DISTINCT FROM to_state OR from_active IS DISTINCT FROM to_active`, except REGISTER/BASELINE/ALLOCATED/DEALLOCATED (ALLOCATED and DEALLOCATED keep state and flag and record an organization change; test-design finding F-02).
- Index `(vehicle_id, vehicle_version)` (from the UNIQUE constraint): per-vehicle timeline.
- Index `(organization_id, changed_at)`: WW-90 period queries.

**RLS:** ENABLE + FORCE, with a policy identical to `vehicle_tenant` (V7) on `organization_id` (XD-16).

**Append-only** (Engineering recommendation): the application role gets INSERT and SELECT only (no UPDATE or DELETE grant), or a `BEFORE UPDATE OR DELETE` trigger raises. The choice depends on how roles are granted in `db/init` (to confirm in implementation).

**Initial entries** (Reviewer decision, Q11): REGISTER on every new registration; BASELINE for each vehicle that exists when the migration runs: `INSERT ... SELECT` one row per vehicle with its current state, flag, organization and version, `actor_kind='SYSTEM'`, `changed_at = now()`. No earlier history is invented. Flyway migrates as `POSTGRES_USER` (`app/db/init/01-app-role.sh:3`, `app/compose.yml:140`), a superuser in the official image that bypasses RLS; `FORCE` alone would *not* exempt a plain owner (V7 header), so the migration sets `SET LOCAL app.cross_organization = 'on'` before the backfill. Verify with `FlywayUpgradeIT`.

**Migration:** "vehicle lifecycle history table with RLS and BASELINE backfill", one migration, after PR #84's migration, next free number at rebase.

## Signals and booking-side entities

- `VehicleWithdrawn` is published in memory after commit ([C2](contracts/fleet-api-vehicle-withdrawn.md)). Its delivery is **not** the guarantee: the durable record is the persisted vehicle state (`active=false` or `RETIRED`), which the booking-side recovery sweep reads (FR-018, Q13). No outbox table unless the WW-30 owner prefers one.
- Booking, equivalent vehicle, booking warning and the "handled" marker are owned by WW-30 ([C4](contracts/booking-api-reassignment.PROPOSED.md), developer contract).
