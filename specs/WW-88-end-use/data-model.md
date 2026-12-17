> Status: Draft / Pending independent approval. Approver: none.

# Data model: WW-88

WW-88 creates no table and adds **no migration**. It needs the columns, the FK and the two CHECKs below on the `trip` table; they are requested from WW-87's `trip_and_ledger` migration (branch `WW-87-start-use`, `specs/WW-87-start-use/data-model.md`: cross-story contract to confirm, ARCH-23). The `booking` columns are WW-30's (branch `WW-30-booking`, `specs/WW-30-booking/data-model.md`, the single column list). Domain classes have no Spring or JPA.

## Trip: columns used by the return

| Column | Type | Written by WW-88 | Rule |
| --- | --- | --- | --- |
| `status` | text CHECK in (`STARTING`,`IN_PROGRESS`,`OVERDUE`,`COMPLETED`,`RECOVERED`,`START_FAILED`) | `IN_PROGRESS`/`OVERDUE` → `COMPLETED` | conditional update `WHERE status IN ('IN_PROGRESS','OVERDUE')` |
| `actual_end` | timestamptz null | yes, from the injected clock | |
| `end_hub_id` | uuid null | yes | FK `(end_hub_id, organization_id)` → `hub (id, organization_id)` (hub has `UNIQUE (id, organization_id)`, WW-105): a trip can only end at a hub of its organization, as a database backstop of BR10 |
| `full_hub_extension_at` | timestamptz null | set once | `UPDATE … WHERE full_hub_extension_at IS NULL`; never cleared |
| `planned_end`, `actual_start`, `department_id`, `vehicle_id`, `start_hub_id`, `booking_id`, `organization_id`, `subject` | | read only | from WW-87 |
| `version` | bigint | incremented | |

Constraints (proposed):

```sql
CHECK (status <> 'COMPLETED' OR (actual_end IS NOT NULL AND end_hub_id IS NOT NULL AND actual_end >= actual_start))
CHECK (full_hub_extension_at IS NULL OR status IN ('IN_PROGRESS','OVERDUE','COMPLETED','RECOVERED'))
-- already planned by WW-87: UNIQUE (booking_id) WHERE status <> 'START_FAILED'
-- index for WW-24: (organization_id, actual_end) WHERE status = 'COMPLETED'
-- index for WW-118: (status, planned_end) WHERE status IN ('IN_PROGRESS','OVERDUE')
```

`actual_end` stays null for `RECOVERED` (the trip never ended by a return); its closing instant belongs to WW-118's column, not to `actual_end`.

## Booking: early return quota release (XD-22 decided)

One write, `quota_end := least(quota_end, actual_end)`: a late or overdue trip never extends it. `actual_end >= actual_start >= start_at` (a trip starts when its window is open, WW-87), so WW-30's `quota_end >= start_at` CHECK holds. **`blocked_until` is never touched** (it never shrinks): `blocked_until >= end_at` keeps holding and an early return cannot fail a booking CHECK. Freeing the vehicle early is not part of XD-22 or any official text and is not in I4; if the PO wants it, WW-30's CHECK would have to relax to `blocked_until >= quota_end` (new PO question). Booking `status` stays `STARTED`. Writer: WW-88; columns and predicate: WW-30.

## Ledger entry (WW-87's table): the row WW-88 causes

`kind = 'DEPOSIT_RELEASE'`, `idempotency_key = 'trip:{tripId}:DEPOSIT_RELEASE'`, `UNIQUE (trip_id, kind)`, `status = 'PENDING'` at insert, amount = the hold amount. Everything else (states, attempts, provider reference) is WW-87's design and is referenced only.

## Fleet (existing): effect of a return

`vehicle.current_hub_id` null → end hub; `vehicle.state` `IN_USE` → `AVAILABLE` or `MAINTENANCE`; `active` unchanged; history entry with the cause `TRIP_ENDED`, which WW-87 adds with the other three causes (WW-30 `contracts/required-api-additions.md`, A4). No schema change in WW-88 (the history cause is a text value).

## Invariants asserted after every concurrency test (planned)

| Id | Invariant |
| --- | --- |
| I1 | per hub: occupancy ≤ effective capacity (BR11) |
| I2 | per trip: at most one `COMPLETED` transition; `COMPLETED ⇒ actual_end, end_hub_id` set; the vehicle is at `end_hub_id` or has since left it through a later trip or relocation |
| I3 | per trip: ledger rows of kind `DEPOSIT_RELEASE` ≤ 1 |
| I4 | per trip: `full_hub_extension_at` set at most once (value never changes after first set) |
| I5 | a vehicle of a `COMPLETED` trip is not `IN_USE` with that trip as its latest trip |
| I6 | a vehicle in `MAINTENANCE` before the return is still in `MAINTENANCE` after it unless a ticket resolution released it |
| I7 | every `end_hub_id` belongs to the trip's organization |
