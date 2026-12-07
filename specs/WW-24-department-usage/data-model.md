> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-07, XD-19, XD-22, PO-24-1 to PO-24-4; developer contracts with WW-30, WW-23, WW-22, WW-88.

# WW-24 — Data model

WW-24 **stores nothing**. No table, column or migration. The values below are computed per request in `reporting/domain`, which has no Spring or JPA dependencies.

## CurrentDepartmentUsage (computed, Phase 1)

| Field | Meaning | Source |
| --- | --- | --- |
| departmentId, departmentName | The department | `organization.api` (WW-22) |
| effectiveQuota | min(configured quota, allocated vehicles `F`), integer ≥ 0 | `organization.api` (WW-23), XD-07 |
| configuredQuota | Stored quota, integer ≥ 0; shown only when ≠ effective | `organization.api` (WW-23), XD-07 |
| usage | Bookings consuming quota at `asOf`, by the booking's stored department | `booking.api` (WW-30), BR2 predicate, BR19 |
| percentage | usage ÷ effectiveQuota × 100, one decimal, uncapped; absent when effectiveQuota = 0 | derived |
| state | `BELOW` (usage < eff.), `FULL` (usage = eff. > 0), `OVER` (usage > eff.), `NO_CAPACITY` (eff. = 0 and usage = 0) | derived |

**Invariants:** usage ≥ 0; every department of the organization appears exactly once, including those with no bookings (usage 0, AC4); only the caller's organization appears; `state` is total (exactly one value for any usage ≥ 0, effectiveQuota ≥ 0).

## HistoricalDepartmentUsage (computed, Phase 2)

| Field | Meaning |
| --- | --- |
| departmentId | The booking's stored department |
| vehicleSeconds | Σ max(0, min(actualEnd, periodEnd) − max(actualStart, periodStart)) over Completed trips; whole seconds (`long`) |
| vehicleHours | vehicleSeconds ÷ 3600, rounded to one decimal for display only |
| completedTrips | Number of Completed trips with periodStart ≤ actualEnd < periodEnd |

**Invariants:** both ≥ 0; a trip outside the period adds 0; for adjacent periods P1, P2 over the same set of trips, seconds(P1) + seconds(P2) = seconds(P1 ∪ P2) and trips(P1) + trips(P2) = trips(P1 ∪ P2); Recovered, in-progress and Overdue-not-closed trips add nothing (XD-19).

## Period (value object)

- Input: `from`, `to` as Lisbon calendar dates, `to` exclusive. Instants: `from` 00:00 Europe/Lisbon → UTC, `to` 00:00 Europe/Lisbon → UTC.
- Valid when `from < to`, `to ≤ from + 1 year`, and `from` is not after today (Lisbon). Otherwise 422 `VALIDATION_FAILED` (XD-14).
- Default when both are omitted: last full calendar month.

## Section availability

Each section (current, historical) carries `available`. When false, its numbers are absent, never 0.

## Read from other modules (owned elsewhere)

- **Department:** id, organization, name (WW-22).
- **Quota:** configured and effective per department (WW-23).
- **Booking:** stored department, planned interval, status, actual end (WW-30).
- **Trip:** actual start and end, final status, booking department (WW-87/WW-88).
