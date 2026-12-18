> Status: Draft — review consolidated 2026-12-07; not approved. PROPOSED developer contract with the WW-30 owner.

# C4 — Booking reassignment: PROPOSED, developer contract with the WW-30 owner

**This is not an agreed contract.** The booking module belongs to WW-30 (Afonso Amorim, in his developer role). WW-91 owns the behaviour of the reassignment and its acceptance tests; where it runs (inside booking) is fixed by the register (XD-11); who writes which part and the exact shape are to agree with Afonso. Consumers must cite the version WW-30 publishes, not this draft.

**Not validated against booking code:** no WW-30 branch exists on `origin` (checked 2026-12-07). Before implementation starts, this draft must be checked against the booking code that actually exists.

## Why one operation

Three stories need the same move:
- WW-91: deactivation and retirement;
- WW-28: telemetry blocking fault;
- WW-32: reported blocking fault.

WW-87 needs the same logic for one booking at trip start (swap when the vehicle is not usable, D-02, BR20). Telemetry may depend only on fleet (Table 4.4), so WW-28 reaches booking through the fleet signal (C2). The operation is therefore reason-agnostic and idempotent.

## Draft shape (package `pt.ua.workwheels.booking.api`)

```java
public interface BookingReassignment {
    /** Reassigns every booking in scope on the vehicle, one transaction per booking. Idempotent. */
    ReassignmentReport reassignBookingsOf(UUID vehicleId, String reason, long vehicleVersion);

    /** Same rules for one booking; reused by the trip-start swap (WW-87). */
    Outcome reassignBooking(UUID bookingId, Instant at);
}

public record ReassignmentReport(UUID vehicleId, List<Outcome> outcomes) {}
public record Outcome(UUID bookingId, Kind kind, UUID newVehicleId /* null unless MOVED */) {
    public enum Kind {
        MOVED,              // swapped in place; no user notice
        KEPT_NO_EQUIVALENT, // no candidate: booking kept; warning derived at read time (P3/A)
        SKIPPED             // no longer in scope, or vehicle offerable again: nothing to do
    }
}
```

A technical failure (exception, lost race after all candidates) is **not** an outcome: the transaction rolls back, the booking stays unhandled, and the recovery sweep processes it later. It stores nothing; the derived warning may show until recovery swaps the booking.

## Draft rules (provenance in brackets)

1. **Bookings in scope:** Confirmed, trip not started, not expired (start deadline = min(start + no-show, end)), including bookings whose start window is already open [Reviewer decision P2/A; D-15 PO decision; XD-09].
2. **In-place swap:** booking id, user, organization, original department (BR19), hub, interval and quota usage are unchanged. Never cancel-and-recreate; the booking is kept even if the department quota was lowered since [Official requirement BR2, BR19; review report §4].
3. **Candidate:** D-17 "same organization, hub and type, allowed for the department, active and not in maintenance; ranked as in BR20" [PO decision recorded in WW-107, PR #80 not merged yet], with:
   - vehicle-type eligibility taken from the booking's accepted-conditions snapshot (XD-09, XD-10; deny-list of WW-23) [P4/A, Pending PO approval as a BR4 clarification];
   - only vehicles whose `currentHub` is the booking's hub now; no prediction of returns or arrivals [P5/A, Reviewer decision; XD-13];
   - free for the whole interval including the booking's own turnaround buffer (BR1, BR22);
   - no minimum battery for a future booking; BR4 and D-02 apply at start [Reviewer decision];
   - ranking by BR20 (most slack after the previous booking, then highest battery), then a deterministic tie-break defined by WW-30.
4. **Concurrency:** lock the booking, then the vehicles involved in ascending id (XD-17). Under the locks, re-check that the booking is still in scope and that the withdrawn vehicle is still not offerable (else `SKIPPED`), and that the candidate is still free. The exclusion constraint is the final guard; on a lost race, try the next candidate [Engineering recommendation; ADR 0003].
5. **Open window:** if the booking's window is open, the old vehicle goes Reserved → Available and the new one Available → Reserved in the same transaction, through `fleet.api`, recorded in the lifecycle history [Developer contract with WW-30 and WW-87].
6. **No candidate:** outcome `KEPT_NO_EQUIVALENT`. The booking stays Confirmed on the withdrawn vehicle; the swap is retried when the window opens and at trip start via `reassignBooking` [P3/A, Pending PO approval, XD-11]. While it waits: a deactivated vehicle becomes Reserved (still inactive) when the window opens; a Retired vehicle never changes state. The trip never starts on the withdrawn vehicle: the start is refused and the booking is released at the no-show deadline with no fee (BR21) [part of P3/A, Pending PO approval, XD-11; implementation: Developer contract with WW-87]. The warning in My Bookings is derived from current state when My Bookings is read (a Confirmed, not-started booking whose vehicle is inactive or retired and not yet swapped); no warning is stored, so it disappears when the vehicle is reactivated or the booking is swapped [what the user sees: P3/A, Pending PO approval; derivation: Developer contract with WW-30].
7. **Success:** no notice (ADR 0013, Jira AC3).
8. **Tenancy:** the handler binds the organization from the `VehicleWithdrawn` event before its transaction starts (XD-16); candidates are restricted to the booking's organization (BR17). It never switches to system scope inside a running transaction.
9. **Recovery:** a booking-side sweep (at start-up, and periodically if the WW-30 owner wants it; the trip-start retry already covers late cases) lists candidate bookings before any transaction, then runs each booking's transaction bound to that booking's organization (XD-16). It runs the same per-booking logic for every Confirmed, not-started booking on a vehicle that is inactive or retired and not yet handled. Not for vehicles in maintenance: that trigger belongs to WW-28/WW-32. Handling is idempotent [Engineering recommendation, XD-11; an outbox is acceptable if the WW-30 owner prefers it].
10. **Fleet side never waits:** fleet publishes after commit and never holds the vehicle lock while booking rows are locked (XD-17).

## Interaction with D-04 (mention only)

For a blocking fault during a trip, *when* this runs (at the fault or at the return) is PR #80 review point 4 (Q14). The operation does not depend on that choice.

## Questions for the WW-30 owner

- Who writes the booking-side code (WW-91 author inside booking, or WW-30), and who reviews.
- Where the "handled" marker lives on the booking, and how My Bookings derives the warning (nothing stored).
- Recovery sweep vs outbox.
- The deterministic tie-break of BR20.
