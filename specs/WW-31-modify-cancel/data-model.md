> Status: **Draft / Pending independent approval.** Approver: none. WW-31 adds no table, no column and no migration. The `booking` table, its columns, CHECKs and indexes are defined once, in branch `WW-30-booking`, `specs/WW-30-booking/data-model.md`; this file only says what WW-31 reads and writes and which invariants it relies on.

# Data model: WW-31

## `booking` columns used (owner: WW-30)

| Column | Read | Written by WW-31 | Note |
|---|---|---|---|
| `id`, `organization_id`, `subject` | yes | no | owner check `subject = :subject`; RLS on `organization_id` |
| `department_id` | yes | never | fixed at acceptance (BR19, XD-08); the quota of a change uses it |
| `hub_id`, `vehicle_type`, `destination_hub_id` | yes | never | a change cannot move hub, type or destination |
| `vehicle_id` | yes | change (swap) | locked after the booking, before the write (I1) |
| `start_at`, `end_at` | yes | change | `end_at = start_at + duration`; `end_at > start_at` |
| `blocked_until` | yes | change | `end_at` + the **current** turnaround, read at the change. Never shrinks otherwise |
| `quota_end` | yes | change | `= end_at` for a `CONFIRMED` booking (XD-22 shrinks it only at an early return, WW-88) |
| `no_show_deadline` | yes | change | recomputed with `booking.domain.BookingDeadlines.noShowDeadline(start, end, noShow)` (WW-30) and the current rule; the formula (approved XD-09: `min(start + noShow, end)`) lives only in that function |
| `rules_version`, `max_duration_min`, `min_battery_pct`, `no_show_min`, `deposit_cents`, `deposit_currency` | yes | change (which values are stored: Q5) | XD-09 approved; exact change-specific re-snapshot mapping to confirm with WW-30 (Q12) |
| `status` | yes | cancel (`CONFIRMED` to `CANCELLED`) | CHECK in (`CONFIRMED`, `STARTED`, `CANCELLED`, `RELEASED`) |
| `status_changed_at` | yes | cancel | set once when the status leaves `CONFIRMED`; the API field `cancelledAt` is this value of a `CANCELLED` row. There is no `cancelled_at` column |
| `cancel_reason` | yes | cancel | `USER` (owner route) or `PERSON_UNAVAILABLE` (port). Splitting the second needs a cause parameter on Francisco's port (Q9) |
| `version` | yes | cancel and change (+1) | optimistic check on change; a replay or a no-op does not bump it |

Not stored by anyone (so never written here): `turnaround_min` (= `blocked_until - end_at`), `needs_reassignment_since` (the warning is derived at read time, XD-11), generated range columns. Queries repeat the exact expressions `tstzrange(start_at, blocked_until, '[)')` and `tstzrange(start_at, quota_end, '[)')` so WW-30's indexes are used.

## Transitions owned by WW-31

| From | To | Trigger | Guard (under the booking lock) | Effects, same transaction |
|---|---|---|---|---|
| `CONFIRMED` | `CANCELLED` | owner cancel (`BookingCancellation.cancelOne`) | owner, request role gate; no account lock | the shared per-booking step of WW-30 (see below) |
| `CONFIRMED` | `CANCELLED` | port (`cancelAllOf`, WW-30) | `subject` match | same step, batched |
| `CONFIRMED` | `CONFIRMED` | owner change | `now < start_at`, new interval valid | row rewritten; maybe new vehicle; no fleet write |
| `CANCELLED` | `CANCELLED` | cancel replay | none | none; 200 |

Shared per-booking step (one place, used by owner cancel, port, and from WW-87 by the no-show release): `Booking.cancel(now, reason)`, status and `status_changed_at` written after the vehicle lock. WW-87's PR extends it with: a `STARTING` attempt becomes `START_FAILED(BOOKING_CANCELLED)` plus `Deposits.requestRelease(tripId, BOOKING_CANCELLED)`, and a `RESERVED` vehicle gets `VehicleHubs.releaseReservation(vehicleId)` (only when no other `CONFIRMED` booking of that vehicle has `start_at <= now`, checked under the vehicle lock). Before WW-87 no attempt or reservation can exist, so WW-31 needs no stub.

Refused: change on `CANCELLED`/`RELEASED`/`STARTED`/window open; cancel on `RELEASED`/`STARTED`.

## Invariants

- **I-1** No two bookings in `CONFIRMED`/`STARTED` of one vehicle, whatever the organization of the rows, have overlapping `[start_at, blocked_until)` ranges (exclusion constraint `booking_no_overlap`, WW-30).
- **I-2** Per department, at every instant, simultaneous `CONFIRMED`/`STARTED` bookings (range `[start_at, quota_end)`, no buffer) do not exceed the effective quota at the time each was accepted or changed; lowering the quota keeps existing ones (BR2).
- **I-3** A `CANCELLED` booking has `status_changed_at` and `cancel_reason` (CHECK `booking_cancel_reason_ok`) and no trip other than `START_FAILED`.
- **I-4** Cancel is applied once: `status_changed_at` is written once and never changes.
- **I-5** A refused change leaves every column and `version` as before.
- **I-6** `department_id`, `hub_id`, `vehicle_type`, `subject`, `organization_id` never change after creation.
- **I-7** Quota usage is derived (count of `CONFIRMED`/`STARTED` rows by the shared predicate); WW-31 introduces no counter, so a second release is impossible by construction.

## Pure domain signatures (no Spring, no JPA; planned)

```
Booking.cancel(Instant now, CancelReason reason) -> Cancelled | AlreadyCancelled | Refused(IN_PROGRESS | RELEASED | ALREADY_USED)
Booking.reschedule(Instant now, Interval requested, RuleValues current, VehicleId chosen) -> Rescheduled | Refused(CANCELLED | RELEASED | IN_PROGRESS | WINDOW_OPEN | ALREADY_USED)
```
`Booking.cancel` is WW-30's method; WW-31 uses it. Availability, quota and vehicle choice are decided by the application layer and passed in; the domain only guards state and invariants.
