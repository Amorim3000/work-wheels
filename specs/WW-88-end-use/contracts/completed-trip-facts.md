> Status: Draft / Pending independent approval. Approver: none. Producer: WW-88 (module `booking`). Consumers: WW-24 (Francisco), WW-89 and WW-90 (Nuno). Read-side contract; nothing here is agreed with the consumers.

# Contract: completed trips as facts for reports

## What WW-88 guarantees once a trip is `COMPLETED`

`status`, `actual_start`, `actual_end`, `start_hub_id`, `end_hub_id`, `department_id` (copied from the booking at acceptance, BR19), `vehicle_id`, `planned_end`, `full_hub_extension_at` never change again. A `COMPLETED` trip never goes back or to another state. `actual_end ≥ actual_start`, `end_hub_id` not null (database CHECK, `data-model.md`).

## Consumers

| Consumer | Needs | Existing / proposed | How it is fed |
| --- | --- | --- | --- |
| WW-24 department usage (history) | Completed trips of an organization, department, actual start and end | Port `reporting.domain.CompletedTripSource.completedBetween(organizationId, from, to)` exists on branch `WW-24-department-usage` (head 00954d9); adapter **proposed** by WW-24 (`specs/WW-24-department-usage/contracts/booking-reads.PROPOSED.md`) | booking publishes the **only** completed-trip read, `booking.api.CompletedTrips.between(UUID organizationId, Instant from, Instant to)` (`TripReads.completedTrips` is deleted from WW-87's text); an adapter in `reporting` implements the port. Predicate: `status = 'COMPLETED' AND actual_start < to AND actual_end >= from` (end bound inclusive, as in the port). `RECOVERED`, `OVERDUE`, active and `START_FAILED` are excluded (XD-19 pending PO). Read-only REPEATABLE READ, no lock, throws when it cannot answer. |
| WW-24, change requested | the port's `CompletedTrip(departmentId, actualStart, actualEnd)` has no trip id, so duplicates cannot be detected | proposed change | add `tripId` to the record (WW-24 owner; marked as contract to confirm) |
| WW-89 my trips and charges | own trips, start and end hub, start and end time, one charge line ("no charge" or the overtime amount, "billed to department"), history newest first, paginated; active trip with "return by" | proposed | `booking.api` read `TripReads.historyOf(subject, cursor, size)` (added by WW-88, listed in WW-87's `trip-lifecycle.md`; owner subject only; another user's trips never returned) plus a billing read of the `OVERTIME` entry per trip (WW-118/WW-89). The deposit hold and release are never listed (ADR 0012). The active trip's `returnBy` comes from the same rules as `GET /trips/{id}`. |
| WW-90 KPIs | in-use time of vehicles (utilisation), uses per vehicle per day | proposed | both in-use duration and started-uses count come from `VehicleLifecycleHistory` (`TRIP_STARTED` / `TRIP_ENDED` entries written by fleet, A4 in WW-30 `required-api-additions.md`), because Spec §5 defines uses as **trips started** (`IN_PROGRESS`, `OVERDUE`, `RECOVERED` also started) and `CompletedTrips.between` has no `vehicleId` and is single-org. Whether `RECOVERED` trips count as in use until recovery is for the PO / WW-90. Missing data shows "unavailable", never 0 (WW-90 AC5). |

## Rules

- Completion time and end hub are visible to the consumers only after commit; a refused full-hub attempt is not a trip fact.
- No consumer reads `ledger_entry` of the release; the dashboard shows no deposit line.
- Early return and quota: if XD-22 is accepted, WW-30's quota predicate uses `quota_end`; WW-24's usage-now and WW-88's shrink must use the one predicate. WW-88 only writes `quota_end` (FR-016); `blocked_until` never changes.
- All reads run in the caller's tenant scope; organization is an argument and is applied also when the database scope is cross-organization (WW-24 rule).

## Contract tests (planned)

Boundary `actual_end = from` counted in this period; `actual_end = to` **not** counted in this period (it IS counted in the next period whose `from = to`); a trip spanning a boundary has its seconds clipped per period and is counted once in the period where `from <= actual_end < to` (matching `WW-24` `HistoricalDepartmentUsage`); recovered, overdue and active trips excluded; department is the booking's, not the employee's current one; two organizations; read does not lock; consumers receive the same row with `tripId` after a repeated end request (no duplicate).
