> Status: Draft for review, not approved. Prepared 2026-12-07.

# WW-91 — Data model

**Proposed, pending review.** Flyway: next free version at merge time (V9 is taken by PR #84).

## Vehicle (existing, unchanged schema)

`vehicle(id, identifier, type, state, organization_id, version, active)`:
- the table is from `V1__vehicle.sql`;
- `active` and the case-insensitive identifier index are from `V5__vehicle_active_and_identifier_key.sql`;
- RLS is from `V7__tenant_row_level_security.sql`.

`current_hub` arrives with WW-105 (D-05). WW-91 adds no column.

### Operation rules (domain, `Vehicle`)

| Current state | active | activate | deactivate | retire |
| --- | --- | --- | --- | --- |
| AVAILABLE | false | → active=true | no-op (Q10) | → RETIRED (active per Q8) |
| AVAILABLE | true | no-op (Q10) | → active=false; signal C2 | → RETIRED; signal per Q7 |
| RESERVED | any | → active=true | [Q6] | [Q7]: diagram has no edge |
| IN_USE | any | → active=true | [Q6] | **refused**, `currentState=IN_USE` |
| MAINTENANCE | any | → active=true, **stays MAINTENANCE** (AC2) | → active=false, stays MAINTENANCE | → RETIRED |
| RETIRED | any | **refused**, `currentState=RETIRED` | **refused** | **refused** |

No operation changes `state` except retire.

## Vehicle lifecycle change (new)

| Column | Type | Notes |
| --- | --- | --- |
| `id` | uuid PK | |
| `vehicle_id` | uuid NOT NULL, FK `vehicle(id)` | No cascade delete (vehicles are never deleted) |
| `organization_id` | uuid NULL | Copy at the time of the change (Q11 d); drives RLS |
| `changed_at` | timestamptz NOT NULL | From the injected `Clock` |
| `actor_kind` | varchar(8) NOT NULL, CHECK IN ('USER','SYSTEM') | |
| `actor_subject` | varchar(64) NULL | OIDC subject when USER; CHECK (actor_kind <> 'USER' OR actor_subject IS NOT NULL) |
| `cause` | varchar(32) NOT NULL | ACTIVATE, DEACTIVATE, RETIRE, REGISTER, BASELINE, or the cause from other stories (e.g. BLOCKING_FAULT, TRIP_START) |
| `from_state` / `to_state` | varchar(32) | Same CHECK set as `vehicle.state`; `from_state` NULL only for REGISTER/BASELINE |
| `from_active` / `to_active` | boolean | `from_active` NULL only for REGISTER/BASELINE |

**Constraints and indexes**
- CHECK: the row is a real change, `from_state IS DISTINCT FROM to_state OR from_active IS DISTINCT FROM to_active`, except REGISTER/BASELINE.
- Index `(vehicle_id, changed_at)`: per-vehicle timeline.
- Index `(organization_id, changed_at)`: WW-90 period queries.

**RLS:** ENABLE + FORCE, with a policy identical to `vehicle_tenant` (V7) on `organization_id`.

**Append-only** (proposed): the application role gets INSERT and SELECT only (no UPDATE or DELETE grant), or a `BEFORE UPDATE OR DELETE` trigger raises. The choice depends on how roles are granted in `db/init` (to confirm in implementation).

**Backfill** (if Q11 c is accepted): `INSERT ... SELECT` one BASELINE row per existing vehicle with its current state, flag and organization, `actor_kind='SYSTEM'`, `changed_at = now()`. Flyway migrates as `POSTGRES_USER` (`app/db/init/01-app-role.sh:3`, `app/compose.yml:140`), which is a superuser in the official image and so bypasses RLS. Note that `FORCE` alone would *not* exempt a plain owner (V7 header). To be safe in any environment, the migration sets `SET LOCAL app.cross_organization = 'on'` before the backfill. Verify with `FlywayUpgradeIT`.

## Signals and booking-side entities

- `VehicleWithdrawn` is an in-memory event, not persisted ([C2](contracts/fleet-api-vehicle-withdrawn.md)). An outbox would add a table (Q13).
- Booking, equivalent vehicle and in-app notice are owned by WW-30 / Q1 / Q4 ([C4](contracts/booking-api-reassignment.PROPOSED.md)).
