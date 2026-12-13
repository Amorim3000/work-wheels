> Status: Draft — review consolidated 2026-12-07; not approved.

# Data model: WW-33 — Relocate vehicles between hubs

Engineering recommendation (research R1). Only `relocation_route` is owned by this story; the rest is consumed.

## Owned: `relocation_route` (maintenance module)

| Column | Type | Rule | Source |
| --- | --- | --- | --- |
| `ticket_id` | uuid PK, FK → `maintenance_ticket(id)` | ticket kind must be `RELOCATION` (service check) | §3.3.3; WW-116 |
| `organization_id` | uuid NOT NULL | the vehicle's organization at creation; drives RLS | BR17, ADR 0016, XD-16 |
| `origin_hub_id` | uuid NOT NULL, FK → hub | hub of `organization_id`; equals the vehicle's current hub at creation and start | AC1, Q5 |
| `destination_hub_id` | uuid NOT NULL, FK → hub | hub of `organization_id`; `CHECK (destination_hub_id <> origin_hub_id)` | AC1, FR-004 |

- The vehicle id, status, priority, deadline, assignee, times and history are on the WW-116 ticket and in the WW-35 history; they are not duplicated.
- The route is immutable once created (changing the destination is not requested): a trigger refuses updates.
- Hub FKs are composite, `(hub id, organization_id)`, like `vehicle.current_hub_id` (V12). No operation removes hubs
  today; a future one must decide what happens to the routes that point at them.
- RLS: ENABLE + FORCE, same policy as `vehicle` (V7) and `maintenance_ticket` (V9, PR #84).
- One unresolved relocation per vehicle comes from WW-116's `uq_ticket_unresolved (vehicle_id, fault_category)`.
- Migration: `V20__relocation_route.sql`. No open colleague branch adds a migration above V11 (checked 2026-12-13).

## Domain object `RelocationRoute` (pure Java)

- `ticketId`, `organizationId`, `originHubId`, `destinationHubId`; invariant origin ≠ destination.

## Relocation lifecycle (the WW-35 ticket workflow, XD-13)

```text
OPEN ──assign (WW-116)──▶ ASSIGNED ──start (technician)──▶ IN_PROGRESS ──complete (technician)──▶ RESOLVED
 vehicle at origin          vehicle at origin              currentHub = null           currentHub = destination
                                                           complete refused HUB_FULL ─┘ (stays IN_PROGRESS, retry)
start on IN_PROGRESS / complete on RESOLVED ──▶ no effect, returns current state
```

## Added to `vehicle` (fleet module, WW-33 migration)

| Column | Type | Meaning | Source |
|---|---|---|---|
| `relocating_to_hub_id` | uuid NULL, FK `(hub, organization)` | set when the technician starts a relocation, cleared on completion or confirmed removal; `CHECK`: set only for an allocated vehicle at no hub | XD-13, developer contract with WW-105 |

Hub changes are not vehicle lifecycle changes, so a relocation writes no row in the vehicle history (V19); its record
is the ticket history.

## Consumed

- **Vehicle** (fleet; `current_hub` by WW-105): `id`, `organization_id`, `state`, `active`, `current_hub` (nullable, D-05).
- **Hub** (organization; WW-105): `id`, `organization_id`, physical capacity, `rule_capacity` (nullable); effective = rule capacity if set, else physical (XD-03); occupancy = vehicles with `current_hub` = hub.
- **Maintenance ticket** (WW-116, V9): `id`, `vehicle_id`, `organization_id`, `kind`, `priority`, `blocking` (always false for relocations, Q7), `fault_category` (= `RELOCATION`), `status`, `assignee_subject`, `deadline`, `version`.
- **Ticket history** (WW-35): transition, actor, time.
