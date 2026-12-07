> Status: Draft for review, not approved. Prepared 2026-12-07.

# WW-91 — Research notes

## R1 Figure 3.3: two versions

Figure 3.3 in the Product Specification is an image, so these text sources were used.

**Approved, on main** (`doc/content/requirements/diagrams/vehicle-lifecycle.mmd`):

```text
[*] --> Available : register (inactive) and activate
Available --> Reserved : booking window opens
Reserved --> Available : booking cancelled or no-show timeout
Reserved --> InUse : trip started at a hub
InUse --> Available : trip ended at a hub, no blocking condition
InUse --> Maintenance : blocking fault reported or detected during use
Available --> Maintenance : blocking fault
Reserved --> Maintenance : blocking fault (bookings reassigned)
Maintenance --> Available : ticket resolved, no other blocking condition
Maintenance --> Retired : retire
Available --> Retired : retire
Retired --> [*]
```

**Pending, PR #80 tier (b)** (`doc/content/requirements/diagrams/i4/vehicle-lifecycle.mmd` on `origin/WW-107-open-product-decisions-for-i-4`). It makes these changes:
- `Reserved --> InUse : trip started after the deposit hold is accepted`;
- `InUse --> InUse : blocking fault during the trip, trip continues (D-04)`;
- `InUse --> Maintenance : trip ended at a hub after a blocking fault (D-04), future bookings reassigned`;
- a note "no current hub while in use or in transit (D-05)".

The retire edges are the same in both.

**Edges WW-91 implements:**
- `Available → Retired` and `Maintenance → Retired`;
- the flag changes (activate, deactivate), which are not edges in either diagram, consistent with §3.3.1.

All other edges belong to WW-87, WW-28, WW-32 and WW-35, and are only recorded in the history here.

## R2 Existing behaviour relevant to the guards

- Edit of a retired vehicle → `VehicleNotEditableException`, 409 `VEHICLE_NOT_EDITABLE`, without the current state (`fleet/domain/Vehicle.java:89-91`, `fleet/adapter/web/VehicleExceptionHandler.java:129-132`).
- The type lock uses "state != AVAILABLE" (`Vehicle.java:95-97`). It is unrelated to activation.
- `markUnderMaintenance` keeps the flag unchanged (`Vehicle.java:118-131`). So a blocking fault never changes `active`, consistent with "flag independent of state".

## R3 Dependency direction (Spec Table 4.4)

| Module | Allowed dependencies |
| --- | --- |
| fleet | organization |
| telemetry | fleet (api package) |
| booking | fleet, organization, billing |
| maintenance | fleet, booking, organization |

**Consequences:**
- Fleet cannot call booking.api.
- Telemetry (WW-28) cannot call booking.api either.
- Maintenance (WW-32 via tickets) could.

A signal published by fleet (C2) is the one mechanism every trigger can use. Decision: proposed in Q13.

## R4 Notification

- **Code:** a search of `app/` on main for "notif" found nothing.
- **Docs:** ADR 0012 says warnings are "shown in the app; push or e-mail notifications are an extension (ADR 0017)". Product specification line 72 says "Until notifications exist, user warnings (BR13) are shown in the app".

No source defines storage, placement or ownership. Open: Q4.

## R5 PR #84 and PR #79 overlap (read-only `gh pr diff`)

- **PR #84 (WW-116):**
  - `FleetApi` gains `findById` (returns `VehicleSnapshot(id, identifier, state, active, organizationId)`) and `markUnderMaintenanceUnlessInUse`.
  - `SystemFleetApi` retries up to 5 times on a version conflict and then throws `VehicleBusyException`.
  - `VehicleService` gains `snapshot` and `markUnderMaintenanceUnlessInUse`.
  - `SecurityConfiguration` gains ticket routes, and V9 adds `maintenance_ticket` (with an FK to `vehicle`).
  - `maintenance/domain/VehicleRetiredException` refuses tickets for retired vehicles.

  **Conflicts with WW-91:** textual, in the same four files plus the Flyway version. They are semantically compatible, provided `markUnderMaintenanceUnlessInUse` records history.
- **PR #79 (WW-25 screens):**
  - `Vehicles.tsx` lists state and "offered to clients" (`active`), hides Edit for RETIRED, and counts "Not offered to clients" as `!active`.
  - `api.ts` maps `VEHICLE_NOT_EDITABLE`.

  **Conflicts with WW-91:** only if WW-91 adds UI actions (Q12). Keep the `VEHICLE_NOT_EDITABLE` code stable.

## R6 Alternatives considered for history storage

| Option | Verdict |
| --- | --- |
| History table in fleet, written in the same transaction | **Proposed.** Simple and consistent; RLS like `vehicle` |
| Hibernate Envers or a DB trigger | Rejected (proposal): a trigger does not know the actor; Envers adds a framework and audits the whole row |
| Reconstruct from telemetry history (TimescaleDB, ADR 0005) | Rejected: telemetry history does not hold operator actions or the flag (ADR 0013, "history query" rejected for latest state) |
