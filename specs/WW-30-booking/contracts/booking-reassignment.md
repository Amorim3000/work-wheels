> Status: Draft / Pending independent approval; approver: none. **Proposed** developer contract. Owner: WW-30 (booking module); this is the single text. Behaviour asked for by WW-91 (draft `contracts/booking-api-reassignment.PROPOSED.md` on branch `WW-91-vehicle-activation`, itself "not an agreed contract"). No Java type exists today.

# Contract: `booking.application.BookingReassignment`

One operation moves a booking to an equivalent vehicle. It is reason-agnostic and idempotent. `BookingReassignment` is internal to `booking.application` (no external module depends on `booking`: `fleet`/`maintenance` emit `VehicleWithdrawn` and `booking` listens to it); WW-87 calls it inside `booking`.

```java
public interface BookingReassignment {
    ReassignmentReport reassignBookingsOf(UUID vehicleId, String reason, long vehicleVersion);
    Outcome reassignBooking(UUID bookingId, Instant at);   // the ONLY swap operation: sweep, listener, WW-87 clock and start
}
public record Outcome(UUID bookingId, Kind kind, UUID newVehicleId) {
    public enum Kind { MOVED, KEPT_NO_EQUIVALENT, SKIPPED }
}
```
(Shape from the WW-91 draft; final shape is agreed on the PR, RQ-18.) A technical failure is **not** an outcome: the per-booking transaction rolls back and the sweep retries.

**Calling rule.** `reassignBooking` is a non-transactional orchestrator that binds `TenantContext.call(Scope.of(orgId), () -> txRequiresNew.execute(...))` **before** opening `REQUIRES_NEW` (so `TenantTransactionManager.doBegin` binds the booking's organization instead of the caller's scope — `@Transactional(REQUIRES_NEW)` on a method that sets `TenantContext` inside the body is a no-op for RLS!). It must be called with **no booking, trip or vehicle lock held**, and takes its own locks in this order: booking `FOR UPDATE` → (from WW-87) the booking's `STARTING` attempt → old vehicle ∪ candidate vehicles ascending by id → re-read → write (per-candidate `SAVEPOINT` on `23P01`). A caller that holds locks (the WW-87 clock, start Tx1 and Tx2) ends its transaction first, then calls; the restart rules are in `branch WW-87-start-use, specs/WW-87-start-use/plan.md`. Nothing else swaps a vehicle.

## Who triggers it
| Trigger | Story | Mechanism |
|---|---|---|
| deactivate, retire | WW-91 | `VehicleWithdrawn(DEACTIVATED|RETIRED)` after commit → listener (`@TransactionalEventListener`, `REQUIRES_NEW`; the event carries `organizationId`, which is bound before the transaction) |
| blocking ticket or fault on an `AVAILABLE`/`RESERVED` vehicle | WW-28, WW-32 | nothing is emitted today (`VehicleWithdrawn.Reason.BLOCKED` is never published; `TicketService.java:298-314`, `TelemetryService.java:103-105` in C). Until they emit it (A6, required-api-additions.md), **only the sweep** covers this |
| no usable vehicle at trip start, or at the clock's window opening | WW-87 | `reassignBooking(bookingId, now)` after the caller's rollback |
| vehicle no longer allocated to the booking's organization | WW-30 | sweep (below) |
| lost event, restart | WW-30 | **sweep** (below) |

## Rules (provenance in brackets)
1. In scope: `CONFIRMED`, not expired, including a booking whose window is open [WW-91 draft rule 1; XD-09]. No vehicle is `RESERVED` before WW-87, so WW-30 swaps open-window bookings too, with no fleet call. A vehicle that is no longer allocated to the booking's organization counts as **unusable** (the booking is moved, or kept with the derived warning; a start on it is refused).
2. In place: booking id, owner, organization, `department_id`, hub, interval, `quota_end` and quota usage never change; never cancel-and-recreate; kept even if the quota was lowered since [BR2, BR19].
3. Candidate: same organization, hub and **type from the booking**; allowed type at acceptance (`EligibilityMode.SNAPSHOT`: the stored type is not re-checked, XD-09 pending PO); `active`, allocated to the booking's organization, state not `MAINTENANCE`/`RETIRED`, not relocating, `currentHub` = the booking's hub **now** (no prediction of returns, D-05); free for the booking's own `[start_at, blocked_until)`; battery rule only when the window is open at `at` (the "now" rule applies, D-02), otherwise none for a future booking (D-02/P-3, BR4); ranked by the same `VehicleSelector` as creation (slack, battery, identifier) [D-17; BR20]. Candidates come from the same availability service as creation (required-api-additions.md "Provided").
4. Locks: the order above; re-check under the locks that the booking is still in scope and the old vehicle is still not offerable (else `SKIPPED`) and the candidate still free. The exclusion constraint is the last guard; on a lost race try the next candidate (I1, I2 of plan.md §3).
5. Open window and WW-87: WW-87's PR extends `reassignBooking` in place with `FleetApi.releaseReservation(old)` / `reserve(new)` (A2) for an open window, and updates `trip.vehicle_id` of a `STARTING` attempt in the same transaction. Text of those effects: `branch WW-87-start-use, specs/WW-87-start-use/contracts/fleet-vehicle-effects.md`.
6. No candidate: `KEPT_NO_EQUIVALENT`. The booking stays `CONFIRMED` on the withdrawn vehicle and the swap is retried by the sweep and at trip start. The warning in My Bookings is **derived at read time** (a `CONFIRMED` booking whose vehicle is inactive, retired, in maintenance or not allocated to the organization), never stored [XD-11, pending PO].
7. Success is silent: no user notice (ADR 0013).
8. Tenancy: candidates only from the booking's organization (BR17); never switch to system scope inside a running transaction.

## Recovery sweep (WW-30 delivers and schedules it)
Runs at start-up and every 60 s (configurable). The listing runs in its own short read-only transaction in system scope (`TenantContext.system(() -> tx.execute(...))`, pattern of `JdbcMembershipService.inSystemScope`); each row is then processed in a new transaction opened under `TenantContext.call(Scope.of(row.organizationId()), …)`; the organization comes from the listed row or event, never from a payload; system scope is not authorization (XD-16). It lists the `CONFIRMED` bookings with `no_show_deadline > now` (including open-window bookings covered by Rule 1) whose vehicle is inactive, retired, in `MAINTENANCE`, **not allocated to the booking's organization**, not at the booking's hub, or relocating. Idempotent. A listing outside a transaction would see zero rows under forced row-level security (`TenantTransactionManager`: scope is bound only in `doBegin`).
**Deviation from the WW-91 draft:** its rule 9 leaves maintenance to WW-28/WW-32. Until A6 exists, the sweep is the only guarantee for maintenance (RQ-18).
Planned test: two organizations, no web scope, both organizations' rows found, each processed with only its own scope.

## Consumer expectations (what each story waits for)
| Story | Needs from booking | Status |
|---|---|---|
| WW-91 AC3 | a bean for `VehicleWithdrawn`, `MOVED`/`KEPT_NO_EQUIVALENT`, derived warning, sweep | AC3 untestable until this exists. Jira says WW-91 is not needed first; the listener lands with whichever of WW-30/WW-91 merges second (RQ-18) |
| WW-28, WW-32 | same operation for `BLOCKED`; they emit the event | they must emit it (A6) |
| WW-87 | `reassignBooking` for the clock and the start swap; extends it for open windows | `branch WW-87-start-use` |
| WW-31 | the same `VehicleSelector`, availability service and `RefusalClassifier` for a change | `branch WW-31-modify-cancel` |
| WW-33 | **no reassignment**: only `hasUnfinishedBooking` | booking-ports.md |

Tests (planned): ranking equals creation's; no candidate; lost race on the candidate; lost event plus sweep; listener idempotence; organization binding with no web scope; vehicle moved to another organization; open-window booking swapped; booking creation concurrent with deactivation (no `CONFIRMED` future booking stays on an inactive vehicle unprocessed).
