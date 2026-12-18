> Status: Implemented in WW-30; contract owner WW-30. Independent implementation review remains pending.

# Contract: `booking.application.BookingReassignment`

One internal operation moves a booking to an equivalent vehicle. Booking exposes individual and atomic transaction modes; maintenance calls the public API for the latter.

```java
Outcome reassignBooking(UUID organizationId, UUID bookingId, Instant at); // individual, REQUIRES_NEW
int reassignAllForRelocation(UUID organizationId, UUID vehicleId, Instant at); // atomic, MANDATORY
public record Outcome(UUID bookingId, Kind kind, UUID newVehicleId) {
    public enum Kind { MOVED, KEPT_NO_EQUIVALENT, SKIPPED }
}
```
The maintenance-facing contract is `booking.api.BookingRelocationReassignment`. Individual mode is used by faults and deactivation sweeps. Atomic mode joins WW-33's relocation start transaction. If a booking cannot move or a concurrent booking appears during vehicle locking, an exception aborts the caller transaction, including all earlier swaps and the relocation start. The PO approved these modes in PR #102 comment #7744043540 and PR #117 comment #7744041600.

**Calling rule.** `reassignBooking` is a non-transactional orchestrator that binds `TenantContext.call(Scope.of(orgId), () -> txRequiresNew.execute(...))` **before** opening `REQUIRES_NEW` (so `TenantTransactionManager.doBegin` binds the booking's organization instead of the caller's scope — `@Transactional(REQUIRES_NEW)` on a method that sets `TenantContext` inside the body is a no-op for RLS!). It must be called with **no booking, trip or vehicle lock held**, and takes its own locks in this order: booking `FOR UPDATE` → (from WW-87) the booking's `STARTING` attempt → old vehicle ∪ candidate vehicles ascending by id → re-read → write (per-candidate `SAVEPOINT` on `23P01`). A caller that holds locks (the WW-87 clock, start Tx1 and Tx2) ends its transaction first, then calls; the restart rules are in `branch WW-87-start-use, specs/WW-87-start-use/plan.md`. Nothing else swaps a vehicle.

## Who triggers it
| Trigger | Story | Mechanism |
|---|---|---|
| deactivate, retire | WW-91 | `VehicleWithdrawn(DEACTIVATED|RETIRED)` is published from the fleet transaction's after-commit callback → ordinary event listener opens a new system-scope listing transaction, then each booking is handled under its organization scope in `REQUIRES_NEW` |
| blocking ticket or fault on an `AVAILABLE`/`RESERVED` vehicle | WW-28, WW-32 | nothing is emitted today (`VehicleWithdrawn.Reason.BLOCKED` is never published; `TicketService.java:298-314`, `TelemetryService.java:103-105` in C). Until they emit it (A6, required-api-additions.md), **only the sweep** covers this |
| no usable vehicle at trip start, or at the clock's window opening | WW-87 | `reassignBooking(bookingId, now)` after the caller's rollback |
| vehicle no longer allocated to the booking's organization | WW-30 | sweep (below) |
| lost event, restart | WW-30 | **sweep** (below) |

## Rules (provenance in brackets)
1. In scope: `CONFIRMED`, not expired, including a booking whose window is open [WW-91 draft rule 1; XD-09]. No vehicle is `RESERVED` before WW-87, so WW-30 swaps open-window bookings too, with no fleet call. A vehicle that is no longer allocated to the booking's organization counts as **unusable** (the booking is moved, or kept with the derived warning; a start on it is refused).
2. In place: booking id, owner, organization, `department_id`, hub, interval, `quota_end` and quota usage never change; never cancel-and-recreate; kept even if the quota was lowered since [BR2, BR19].
3. Candidate: same organization, hub and **type from the booking**; requested type matches the booking (department-level type eligibility is out of MVP); `active`, allocated to the booking's organization, state not `MAINTENANCE`/`RETIRED`, not relocating, `currentHub` = the booking's hub **now** (no prediction of returns, D-05); free for the booking's own `[start_at, blocked_until)`; battery rule only when the window is open at `at` (the "now" rule applies, D-02), otherwise no future battery eligibility check (D-02/P-3, BR4). Freshness/battery is still loaded for BR20 ranking. After filtering, the shared selector places all eligible candidates with gap >=60 minutes (including no previous reservation) before candidates with smaller gaps; group 1 sorts by fresh battery then gap descending; group 2 by gap then fresh battery descending. Unknown/stale battery and identifier/id ties retain their existing placement. The threshold is fixed, not eligibility/configuration [PO decision revision 2, 2026-12-16; QA review pending]. Candidates come from the same availability service as creation (required-api-additions.md "Provided").
4. Individual locks: booking `FOR UPDATE`, then old and candidate vehicle rows ascending by id. Atomic relocation begins after maintenance advisory and ticket locks, locks all eligible bookings by id, then locks the old and candidate vehicles together ascending by id. Never take a booking lock while holding a vehicle lock.
5. After atomic vehicle locks, a fresh non-locking query compares live confirmed booking ids with the initially locked set. A changed set aborts the transaction. This catches a booking create that held the vehicle lock first and committed while relocation waited; later creates wait on the old vehicle lock and observe it in transit.
6. Re-check each booking and candidate under locks. The exclusion constraint is the last guard; individual mode tries the next candidate after a lost race. Atomic mode aborts all swaps after any lost race.
7. Open window and WW-87: WW-87's PR extends `reassignBooking` in place with `FleetApi.releaseReservation(old)` / `reserve(new)` (A2) for an open window, and updates `trip.vehicle_id` of a `STARTING` attempt in the same transaction. Text of those effects: `branch WW-87-start-use, specs/WW-87-start-use/contracts/fleet-vehicle-effects.md`.
8. No candidate: individual mode returns `KEPT_NO_EQUIVALENT`; atomic relocation aborts all. The warning in My Bookings is derived at read time.
9. Success is silent: no user notice (ADR 0013).
10. Tenancy: candidates only from the booking's organization (BR17); never switch to system scope inside a running transaction.

## Recovery sweep (WW-30 delivers and schedules it)
Runs at start-up and every 60 s (configurable). The listing runs in its own short read-only `REQUIRES_NEW` transaction in system scope (`TenantContext.system(() -> tx.execute(...))`); each row is then processed in a new transaction opened under `TenantContext.call(Scope.of(row.organizationId()), …)`; the organization comes from the listed row or event, never from a payload; system scope is not authorization (XD-16). Listing uses keyset pagination on `(start_at, id)` across every page, so an initial batch of bookings with no replacement cannot starve later rows. It lists `CONFIRMED` bookings with `no_show_deadline > now` (including open-window bookings covered by Rule 1) whose vehicle is inactive, retired, in `MAINTENANCE`, **not allocated to the booking's organization**, not at the booking's hub, or relocating. Idempotent. A listing outside a transaction would see zero rows under forced row-level security (`TenantTransactionManager`: scope is bound only in `doBegin`).
**Deviation from the WW-91 draft:** its rule 9 leaves maintenance to WW-28/WW-32. Until A6 exists, the sweep is the only guarantee for maintenance (RQ-18).
Planned test: two organizations, no web scope, both organizations' rows found, each processed with only its own scope.

## Consumer expectations (what each story waits for)
| Story | Needs from booking | Status |
|---|---|---|
| WW-91 AC3 | a bean for `VehicleWithdrawn`, `MOVED`/`KEPT_NO_EQUIVALENT`, derived warning, sweep | AC3 untestable until this exists. Jira says WW-91 is not needed first; the listener lands with whichever of WW-30/WW-91 merges second (RQ-18) |
| WW-28, WW-32 | same operation for `BLOCKED`; they emit the event | they must emit it (A6) |
| WW-87 | `reassignBooking` for the clock and the start swap; extends it for open windows | `branch WW-87-start-use` |
| WW-31 | the same `VehicleSelector`, availability service and `RefusalClassifier` for a change | `branch WW-31-modify-cancel` |
| WW-33 | `BookingRelocationReassignment.reassignAllForRelocation` in the same relocation-start transaction; all-or-nothing | PR #117 comment #7744041600 |

Tests (planned): ranking equals creation's; no candidate; lost race on the candidate; lost event plus sweep; listener idempotence; organization binding with no web scope; vehicle moved to another organization; open-window booking swapped; booking creation concurrent with deactivation (no `CONFIRMED` future booking stays on an inactive vehicle unprocessed).
