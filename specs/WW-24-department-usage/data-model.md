> Status: Draft for review, not approved. Prepared 2026-12-07.

# WW-24 — Data model

WW-24 **stores nothing**. It adds no table, column or migration. The values below are computed in memory for each request, in `reporting/domain`, which has no Spring or JPA dependencies.

## DepartmentUsage (computed)

| Field | Meaning | Source |
| --- | --- | --- |
| departmentId, departmentName | The department | `organization.api` (WW-22) |
| quota | The current quota, or "not set" (Q7) | `organization.api` (WW-23) |
| currentUse | Simultaneous bookings at `asOf` | `booking.api` (WW-30), BR2 predicate |
| level | `BELOW` (use < quota), `FULL` (use == quota), `OVER` (use > quota, possible after a lowered quota, BR2) | derived. `OVER` as a separate level is pending Q5 |
| historical | Use in the period, or absent when no period is requested | `booking.api` trips (WW-88). The measure is pending Q2 |

**Invariants:**
- `currentUse >= 0`.
- A department with no bookings has `currentUse = 0` (AC4).
- Every department of the organization appears exactly once, including departments with no bookings.
- Only departments of the caller's organization appear.

## Period (value object)

- `from` and `to`, half-open `[from, to)`, with `from < to`.
- The zone and the maximum length are pending Q3.
- Validation fails with 422 `VALIDATION_FAILED` (ADR 0016).

## Read from other modules (owned elsewhere)

- **Department:** id, organization, name (WW-22).
- **Quota:** per department (WW-23).
- **Booking:** department as attributed at creation, planned interval, status (WW-30).
- **Trip:** booking, actual start and end, status (WW-87/WW-88).
