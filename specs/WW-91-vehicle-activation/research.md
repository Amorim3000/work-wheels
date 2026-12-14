> Status: Draft — review consolidated 2026-12-07; not approved.

# WW-91 — Research notes

## R1 Figure 3.3: two versions

Figure 3.3 in the Product Specification is an image, so these text sources were used.

**On main** (`doc/content/requirements/diagrams/vehicle-lifecycle.mmd`):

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

**Working version for this spec, PR #80** (`doc/content/requirements/diagrams/i4/vehicle-lifecycle.mmd` on `origin/WW-107-open-product-decisions-for-i-4`; PO decisions recorded in WW-107, PR #80 not merged yet). It makes these changes:
- `Reserved --> InUse : trip started after the deposit hold is accepted` (D-16);
- `InUse --> InUse : blocking fault during the trip, trip continues` (D-04);
- `InUse --> Maintenance : trip ended at a hub after a blocking fault, future bookings reassigned` (D-04);
- a note "no current hub while in use or in transit" (D-05).

The retire edges are the same in both. Main's first edge "register (inactive) and activate" reads as if activation were part of entering Available; §3.3.1 says it is not a state transition, which this spec follows.

**Edges WW-91 implements:**
- `Available → Retired` and `Maintenance → Retired` (Reserved and In use refused);
- the flag changes (activate, deactivate), which are not edges in either diagram, consistent with §3.3.1.

All other edges belong to WW-87, WW-28, WW-32 and WW-35, and are only recorded in the history here. The open-window swap (Reserved → Available on the old vehicle, Available → Reserved on the new one) uses WW-87's edges from inside the booking transaction (FR-C3).

## R2 Existing behaviour relevant to the guards

- Edit of a retired vehicle → `VehicleNotEditableException`, 409 `VEHICLE_NOT_EDITABLE`, without the current state (`fleet/domain/Vehicle.java:89-91`, `fleet/adapter/web/VehicleExceptionHandler.java:40-43`).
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

A signal published by fleet (C2) is the one mechanism every trigger can use. Decided in Q13 (Engineering recommendation; developer contract with WW-30), XD-11.

## R4 Notification

- **Code:** a search of `app/` on main for "notif" found nothing.
- **Docs:** ADR 0012 says warnings are "shown in the app; push or e-mail notifications are an extension (ADR 0017)". Product specification line 72 says "Until notifications exist, user warnings (BR13) are shown in the app".

Decided in Q4 (corrected 2026-12-07): the warning is shown in My Bookings and derived from current state at read time, not stored (part of P3/A, Pending PO approval; derivation is a developer contract with WW-30).

## R5 PR #84 and PR #79 overlap (read-only `gh pr diff`)

- **PR #84 (WW-116, open on 2026-12-07):**
  - `FleetApi` gains `findById` (returns `VehicleSnapshot(id, identifier, state, active, organizationId)`) and `markUnderMaintenanceUnlessInUse`.
  - `SystemFleetApi` retries up to 5 times on a version conflict and then throws `VehicleBusyException`.
  - `VehicleService` gains `snapshot` and `markUnderMaintenanceUnlessInUse`.
  - `SecurityConfiguration` gains ticket routes, and a migration adds `maintenance_ticket` (with an FK to `vehicle`).
  - `maintenance/domain/VehicleRetiredException` refuses tickets for retired vehicles.

  **Conflicts with WW-91:** textual, in the same four files plus the Flyway number. They are semantically compatible, provided `markUnderMaintenanceUnlessInUse` records history.
- **PR #79 (WW-25 screens, open on 2026-12-07):**
  - `Vehicles.tsx` lists state and "offered to clients" (`active`), hides Edit for RETIRED, and counts "Not offered to clients" as `!active`.
  - `api.ts` maps `VEHICLE_NOT_EDITABLE`.

  **Conflicts with WW-91:** WW-91 extends this page (Q12): "Offered to clients" becomes "Activation status"; actions per state. Keep the `VEHICLE_NOT_EDITABLE` code stable.

## R6 Alternatives considered for history storage

| Option | Verdict |
| --- | --- |
| History table in fleet, written in the same transaction | **Chosen** (Engineering recommendation). Simple and consistent; RLS like `vehicle` |
| Hibernate Envers or a DB trigger | Rejected: a trigger does not know the actor; Envers adds a framework and audits the whole row |
| Reconstruct from telemetry history (TimescaleDB, ADR 0005) | Rejected: telemetry history does not hold operator actions or the flag (ADR 0013) |

## R7 Reassignment delivery and recovery (Q13, XD-11, XD-17)

| Option | Verdict |
| --- | --- |
| In-memory after-commit event only | Rejected as the guarantee: lost if the process stops between commit and handling |
| After-commit event + booking-side recovery sweep over persisted vehicle state | **Recommended** (Engineering recommendation): no new table in fleet; the sweep finds Confirmed, not-started bookings on inactive or retired vehicles (not maintenance: WW-28/WW-32 own that trigger) that are not yet handled; handler idempotent |
| Transactional outbox in fleet | Acceptable alternative if the WW-30 owner prefers it; more code |
| Kafka or another broker | Rejected (KISS; register XD-11) |
| Fleet calls `booking.api` in the same transaction | Rejected: breaks Table 4.4 and would lock bookings while holding the vehicle lock (XD-17) |

Lock order (XD-17, proposal, deadlock freedom not proven): tx 1 (fleet) locks the vehicle only and reads no bookings; tx 2 (booking) locks the booking, then the vehicles involved in ascending id. The booking-side tenant context is bound to the event's organization before tx 2 starts (XD-16).

## R8 Cross-cutting register references

XD-02 (allocated count includes retired), XD-09 (snapshot of type eligibility), XD-10 (vehicle-type eligibility, deny-list, vs user eligibility), XD-11 (reassignment), XD-12 (retirement and deallocation), XD-13 (`currentHub`), XD-14 (HTTP codes), XD-15 (roles), XD-16 (tenant isolation), XD-17 (lock order), XD-20 (migrations).
