> Status: Draft — review consolidated 2026-12-07; not approved.

# Data model: WW-105

One forward-only Flyway migration, named by purpose: **"hubs and vehicle current hub"**, numbered with the next free version at rebase time (XD-20; PR #84 also adds a migration). Engineering recommendation unless stated.

## Hub (new, owned by `organization`)

| Field | Type | Rule | Provenance |
| --- | --- | --- | --- |
| `id` | uuid PK | generated | — |
| `organization_id` | uuid NOT NULL, FK `organization(id)` | a CLIENT organization | Official requirement (AC1) |
| `name` | varchar(120) NOT NULL | trimmed; `UNIQUE (organization_id, lower(name))` | required: Official; uniqueness: Engineering recommendation |
| `location` | varchar(200) NOT NULL | free text | required: Official; format: Engineering recommendation |
| `latitude` | numeric(8,6) NOT NULL, CHECK −90..90 | | Developer contract with WW-88 |
| `longitude` | numeric(9,6) NOT NULL, CHECK −180..180 | | Developer contract with WW-88 |
| `physical_capacity` | integer NOT NULL, `CHECK (physical_capacity >= 1)` | set by Fleet Manager | Official requirement (AC1, ADR 0011) |
| `rule_capacity` | integer NULL, `CHECK (rule_capacity IS NULL OR (rule_capacity >= 0 AND rule_capacity <= physical_capacity))` (database backstop for `RULE_ABOVE_PHYSICAL`, coordinator decision 2026-12-07) | set by Client Manager in WW-23; no write path in WW-105 | XD-03; column added here so effective capacity has one definition from day 1 (Developer contract with WW-23) |
| `version` | bigint NOT NULL | optimistic lock | Engineering recommendation |
| `created_at` | timestamptz NOT NULL DEFAULT now() | | V3 pattern |

- `UNIQUE (id, organization_id)` for the composite FK from `vehicle`.
- Row-level security: `ENABLE` + `FORCE`, policy as V7 `vehicle_tenant` (XD-16).
- **Effective capacity** = `coalesce(rule_capacity, physical_capacity)`; computed, not stored (XD-03).
- **Occupancy** is not stored: `count(*) FROM vehicle WHERE current_hub_id = hub.id` (F12 option A; no counters, XD-13).

## Vehicle (existing, owned by `fleet`) — change

| Field | Change | Provenance |
| --- | --- | --- |
| `current_hub_id` | new, uuid NULL. NULL = in a trip, in relocation transit, or at the operator's location | PO decision D-05, XD-13 |

- Index `ix_vehicle_current_hub (current_hub_id)`.
- `FOREIGN KEY (current_hub_id, organization_id) REFERENCES hub (id, organization_id)` and `CHECK (current_hub_id IS NULL OR organization_id IS NOT NULL)` (MATCH SIMPLE skips the FK when `organization_id` is NULL, hence the CHECK). Reviewer decision derived from D-05 (same-organization invariant; listed for PO confirmation in the WW-153 page, not PO-approved), enforced as Engineering recommendation.
- Consequence for WW-13: changing a vehicle's allocation requires it to have no current hub first.
- Domain record `Vehicle` gains `UUID currentHubId`; `edit` and `allocatedTo` carry it unchanged.
- Existing rows: `current_hub_id` NULL after migration.
- Relocation-transit marker `relocating_to_hub_id` (uuid NULL, set by WW-33 `startRelocation`, cleared by `completeRelocation`): decided, Developer contract WW-105↔WW-33 (coordinator resolution 2026-12-07). WW-33's migration adds the column and WW-33 adds the initial-placement guard that reads it (merge order: before WW-33 no vehicle can be in transit) ([contracts/vehicle-current-hub.md §3](contracts/vehicle-current-hub.md)).

## Organization (existing) — change

- `hub_margin numeric(3,2) NOT NULL DEFAULT 0.75 CHECK (hub_margin > 0 AND hub_margin <= 1)`. Default: Official requirement (Table 3.1). Per-organization storage: Reviewer decision (report D-WW105-06). No write path in WW-105.

## State and invariants

```text
Vehicle.currentHub:
  null ──placeFromOperatorLocation (WW-105, BR11)──▶ H
  H    ──leaveHubForTrip (WW-87)──▶ null ──parkAtReturn (WW-88, BR11)──▶ H'
  H    ──startRelocation (WW-33)──▶ null ──completeRelocation (WW-33, BR11 at destination)──▶ H''

Invariants:
  I1 (BR11)  every hub: occupancy ≤ effective capacity
  I2 (BR23)  every client organization: C ≥ F      (literal; XD-04 pending)
  I3         vehicle at hub ⇒ hub.organization = vehicle.organization; unallocated ⇒ no hub
  I4         0 ≤ rule_capacity ≤ physical_capacity
```

I1 and I2 are kept by the capacity check under the locks in [contracts/capacity-check.md](contracts/capacity-check.md); I3 and I4 by database constraints. Planned integration tests assert I1–I4 on persisted rows after every concurrency test.
