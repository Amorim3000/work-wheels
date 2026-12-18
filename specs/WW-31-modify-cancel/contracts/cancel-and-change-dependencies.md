> Status: **Consumer view of contracts owned by other stories or modules. Draft / Pending independent approval.** Approver: none. Full text lives with the owner. This is the original consumer contract with PO corrections; inspect [integration-notes.md](../integration-notes.md) for what now exists on upstream branches and which compatibility confirmations remain.

**2026-12-18:** contracts 1 to 9, 12 and 13 exist in the composed base (WW-30 `20191f75` + WW-87/88 `40711785`) and were reused; the "Status" column below is the planning state. Excluded-booking parameters (3 and 4) were added by WW-31 to the shared code.

# What WW-31 needs from others

| # | Contract | Owner (story / person) | What WW-31 requires | Status | If missing |
|---|---|---|---|---|---|
| 1 | `organization.api.AccountGuard.requireActiveShared(subject)` (A5, list in WW-30 `required-api-additions.md`): `SELECT status FROM account WHERE subject=? FOR SHARE`, refuse unless `ACTIVE` | organization (Francisco); built by the WW-86 owner or WW-30 with his yes | first lock of PATCH only; refusal maps to **409** `ACCOUNT_DEACTIVATED`. Cancel has no account lock (Q15(a)) | used by WW-30 CreateBooking on its current branch; confirm integration. Needed because the `account` table belongs to organization (ADR 0001), not because of an ArchUnit rule | a deactivated user could make a new commitment via PATCH |
| 2 | `fleet.api.VehicleHubs.releaseReservation(UUID vehicleId)` (A2; outcomes `RELEASED`, `NOT_RESERVED`, `NOT_APPLICABLE`) | fleet (Francisco); implemented by WW-87 | `MANDATORY`, vehicle already locked by the caller, idempotent, tolerant for an AVAILABLE, in-maintenance, inactive or retired vehicle. No `BookingRef`: booking calls it only when no other `CONFIRMED` booking of that vehicle has `start_at <= now` (checked under the vehicle lock). Called through the shared per-booking step that WW-87 extends | proposed (Q11) | cancel could fail for withdrawn vehicles (FR-016) |
| 3 | `booking.application.Availability` (WW-30's code, contract text in branch `WW-29-availability-search`, `contracts/availability-query.md`) | WW-30 / WW-29 | parameter `excludeBookingId` (`Optional<UUID>`); `AssignResult` with per-vehicle `ExclusionReason`; preserve booking type; live operational checks, no department-level eligibility in MVP | proposed (Q12) | duplicate overlap query in WW-31 |
| 4 | Quota SQL (maximum simultaneity, `id <> :self`) | WW-30 | same fragment as create and `QuotaUsageSource` | proposed (Q12) | duplicate |
| 5 | `VehicleSelector`: BR20 revision 2, gap ≥60 min first, then battery/gap; below threshold gap/battery; deterministic ties | WW-30 | pure function over fresh candidate rows; WW-31 does not rank | proposed | duplicate ranking (forbidden) |
| 6 | `fleet.api.HubVehicles.candidates(hubId, type)` (A1) and `candidate(vehicleId)` (A8) | fleet; implemented by WW-30 | read-only, caller's scope, with state, active, current hub, relocation marker, version | proposed | cannot re-select a vehicle |
| 7 | `booking` table, `BookingDeadlines`, `RefusalClassifier`, Problem-code registry | WW-30 | columns as in WW-30 `data-model.md` (see this story's data-model.md); WW-31 ships no migration | proposed | none: WW-30 merges first (ArchUnit forces its ports) |
| 8 | `billing.api.Deposits.requestRelease(UUID tripId, ReleaseReason reason)` with `BOOKING_CANCELLED` (WW-87, `contracts/billing-ledger-and-deposits.md`) | billing, WW-87 | `MANDATORY` in the caller's transaction; inserts `DEPOSIT_RELEASE PENDING` when a `DEPOSIT_HOLD` is `PENDING` or `SUCCEEDED` (`QUEUED`/`ALREADY_QUEUED`), nothing otherwise (`NOTHING_HELD`); never changes the hold row; no Stripe call; `ledger_entry` is the last lock; Q19 requires durable intent committed before 200 | proposed (Q10) | a hold on a cancelled booking is never released |
| 9 | Trip `STARTING` to `START_FAILED(BOOKING_CANCELLED)` in the shared per-booking step; activation (Tx2) refuses a `CANCELLED` booking | WW-87 | Tx2 re-reads the booking under the booking lock | proposed | activation could resurrect a cancelled booking |
| 10 | Booking clock job (window opening, no-show) | WW-87 | re-reads the booking under its row lock before `reserve` or `RELEASED`; skips non-`CONFIRMED`; re-checks `start_at` (a change moves it) | proposed | races R1 and cancel-vs-open fail |
| 11 | `BookingReassignment.reassignBooking(bookingId, at)` (WW-30, `contracts/booking-reassignment.md`) | WW-30; triggers WW-91, WW-28, WW-32 | `REQUIRES_NEW`, called with no booking, trip or vehicle lock held; booking, then the `STARTING` attempt, then vehicles ascending. `SKIPPED` for a non-`CONFIRMED` booking. No stored marker: the "needs reassignment" warning is derived at read time (XD-11), so a change has nothing to clear | proposed | overlapping writers |
| 12 | `booking.api.TripReads.productTripStatusOfBooking(UUID bookingId)` (WW-87, `contracts/trip-lifecycle.md`) | WW-87 | read under the booking lock: `IN_PROGRESS`/`OVERDUE` gives `BOOKING_IN_PROGRESS` + `tripId`; `COMPLETED`/`RECOVERED` gives `BOOKING_ALREADY_USED`. The booking stays `STARTED` after the trip, so no booking status is added | proposed (Q13) | `BOOKING_IN_PROGRESS` would be wrong after a return |
| 13 | `SecurityConfiguration` entries for the two routes | iam, Francisco | `EMPLOYEE`; CORS has no `PATCH` (Q21) | to request | 403 for everybody |

## Provided to others

| Consumer | What |
|---|---|
| WW-30 | `BookingCancellation.cancelOne` (owner route), next to its `cancelAllOf`, and the tests of both |
| WW-24 | cancelled bookings leave the quota predicate the moment the status changes; no extra read |
| WW-87 | the `CONFIRMED→CANCELLED` transition and its lock order, so that start, no-show and window opening can be tested against it |
| WW-91, WW-28, WW-32 | reassignment skips `CANCELLED`; a successful change leaves a bookable vehicle, so the derived warning disappears |
