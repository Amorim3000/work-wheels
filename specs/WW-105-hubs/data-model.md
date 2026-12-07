> Status: Draft for review, not approved. Prepared 2026-12-07.

# Data model: WW-105

Migration: **next free Flyway version at merge time (V9 is taken by PR #84)**. Forward-only, like V1–V8. Proposed, pending review.

## Hub (new, owned by `organization`)

| Field | Type (proposed) | Rule | Source |
| --- | --- | --- | --- |
| `id` | uuid PK | generated | — |
| `organization_id` | uuid NOT NULL, FK `organization(id)` | a CLIENT organization | Jira AC1, "hubs of each client organization" |
| `name` | varchar(120) NOT NULL | required, trimmed; uniqueness open (RQ-06) | AC1, AC4 |
| `location` | varchar(200) NOT NULL | format open (RQ-06) | AC1 |
| `physical_capacity` | integer NOT NULL, `CHECK (physical_capacity >= 1)` | set by operator; upper bound open (RQ-06) | AC1, ADR 0011 |
| `version` | bigint NOT NULL | optimistic locking for edits | vehicle API pattern |
| `created_at` | timestamptz NOT NULL DEFAULT now() | — | V3 pattern |

- `UNIQUE (id, organization_id)` to support the composite FK from `vehicle` (R3 in [research.md](research.md)).
- Row-level security: `ENABLE` + `FORCE`, policy as V7 `vehicle_tenant`.
- **Effective capacity** is not a column here: = the client rule capacity (column added by WW-23) capped by `physical_capacity`; without a rule, open (RQ-03).
- **Current count** is not stored (option A): `count(*) FROM vehicle WHERE current_hub_id = hub.id`. Under option C it would be a column with `CHECK (current_count <= physical_capacity)`.

## Vehicle (existing, owned by `fleet`) — change

| Field | Change |
| --- | --- |
| `current_hub_id` | new, uuid NULL. NULL = in use, in transit, or not yet placed (D-05) |

- Index `ix_vehicle_current_hub (current_hub_id)` for the count.
- Proposed (RQ-04): FK `(current_hub_id, organization_id) REFERENCES hub (id, organization_id)` and `CHECK (current_hub_id IS NULL OR organization_id IS NOT NULL)`.
- Domain record `Vehicle` (`Vehicle.java:16-24`) gains `UUID currentHubId`; `edit` and `allocatedTo` carry it over unchanged (as they already do for state, active and organization).
- Existing rows: `current_hub_id` NULL after migration (nothing is placed yet). The `hub_id` vehicle attributes written by the WW-77 seed stay untouched by the migration; the seed change is handled by RQ-10.

## Organization (existing) — possible change

- Margin parameter A: per-organization, default 0.75 (Table 3.1). Storage open (RQ-07). If stored here: `hub_margin numeric(3,2) NOT NULL DEFAULT 0.75 CHECK (hub_margin > 0 AND hub_margin <= 1)`; WW-105 adds no write path.

## State and invariants

```text
Vehicle.currentHub:  none ──placeAtHub (BR11 check, hub lock)──▶ H
                     H ──leaveHub (trip start WW-87, relocation start WW-33)──▶ none
                     H ──▶ H' only through relocation (WW-33): leaveHub then placeAtHub
Invariants:
  I1 (BR11) for every hub: count(vehicles at hub) ≤ capacity (per-hub limit, RQ-03)
  I2 (BR23) for every client organization: Σ effective capacities ≥ allocated vehicles (RQ-05)
  I3 (proposed, RQ-04) vehicle at hub ⇒ hub.organization = vehicle.organization
```

I1 and I2 are checked by the capacity check under the locks in [contracts/capacity-check.md](contracts/capacity-check.md). Integration tests assert I1–I3 on persisted state after every concurrency test.
