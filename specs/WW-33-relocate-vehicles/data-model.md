> Status: Draft for review, not approved. Prepared 2026-12-07.

# Data model: WW-33 — Relocate vehicles between hubs

Proposed, pending review. Only `vehicle_relocation` is owned by this story; the other entities are consumed and shown for orientation.

## Owned: `vehicle_relocation` (maintenance module)

| Column | Type | Rule | Source |
| --- | --- | --- | --- |
| `ticket_id` | uuid PK, FK → `maintenance_ticket(id)` | ticket kind must be `RELOCATION` (service check) | Spec §3.3.3; WW-116 |
| `vehicle_id` | uuid NOT NULL, FK → `vehicle(id)` | equals the ticket's vehicle | AC1 |
| `organization_id` | uuid NOT NULL | copied from the vehicle; drives RLS; NOT NULL because unallocated vehicles are out of scope (Q5) | BR17, ADR 0016 |
| `origin_hub_id` | uuid NOT NULL | hub of `organization_id`; equals the vehicle's current hub at creation (Q5) | AC1, AC2 |
| `destination_hub_id` | uuid NOT NULL | hub of `organization_id`; `CHECK (destination_hub_id <> origin_hub_id)` | AC1, FR-004 |
| `created_at` | timestamptz NOT NULL | | |
| `completed_at` | timestamptz NULL | set once; never cleared | AC5 |
| `completed_by` | varchar(64) NULL | subject of the actor (Q3, Q10) | |
| `version` | bigint NOT NULL | optimistic version for route edits if Q4-A is chosen | |

- Hub foreign keys: `REFERENCES hub(id)` once WW-105's table exists (name per WW-105).
- RLS: `ENABLE` + `FORCE`, policy identical to `vehicle_tenant` (V7).
- Index: `(vehicle_id) WHERE completed_at IS NULL` — not unique; uniqueness of unresolved relocation tickets already comes from WW-116's `uq_ticket_unresolved (vehicle_id, fault_category)`.
- Migration: next free Flyway version at merge time (V9 is taken by PR #84).

## Domain object `Relocation` (pure Java)

- Fields as above.
- `complete(actor, now)` → returns a completed copy; on an already completed relocation returns `this` (idempotent).
- Invariants: origin ≠ destination; completed once.

## State of a relocation

```text
created (ticket OPEN) ──assign (WW-116)──▶ ticket ASSIGNED ──complete──▶ completed (ticket RESOLVED per Q3)
          └──────────────────────────────── complete (if Q3 allows completing an unassigned ticket) ─┘
complete on completed ──▶ no-op, returns completed
```

`IN_PROGRESS` and "in transit" are not modelled until Q1/Q3 are decided.

## Consumed

- **Vehicle** (fleet; `current_hub` added by WW-105): `id`, `organization_id`, `state`, `active`, `current_hub` (nullable, D-05).
- **Hub** (organization; WW-105): `id`, `organization_id`, effective capacity, current count (count = vehicles whose `current_hub` is the hub, D-05).
- **Maintenance ticket** (WW-116, PR #84 V9): `id`, `vehicle_id`, `organization_id`, `kind`, `priority`, `blocking`, `fault_category` (= `RELOCATION`), `status`, `assignee_subject`, `deadline`, `version`.
