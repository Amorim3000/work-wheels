> Status: Draft for review, not approved. Prepared 2026-12-07.

# C4 — `booking.api` reassignment of future bookings: PROPOSED, to agree with the WW-30 owner

**This is not a decided contract.** `booking.api` belongs to the booking module (WW-30, Afonso). Who builds it is open ([Q1](../review-questions.md#q1-who-builds-the-bookingapi-reassignment)). WW-91 writes this draft so the discussion starts from something concrete. The booking owner may reshape it entirely; consumers must cite the version WW-30 publishes, not this draft.

## Why one generic operation

Three stories need the same move:
- WW-91: deactivation, maybe retirement;
- WW-28: telemetry blocking fault;
- WW-32: reported blocking fault.

Telemetry may depend only on fleet (Table 4.4), so WW-28 reaches booking through the fleet signal (C2), not by calling booking.api. The operation is therefore reason-agnostic and idempotent.

## Draft shape (package `pt.ua.workwheels.booking.api`)

```java
public interface BookingReassignment {
    /**
     * Moves every future booking of the vehicle to an equivalent vehicle, one transaction per booking.
     * Idempotent: a booking already moved, or already handled with no equivalent, is not processed twice.
     */
    ReassignmentReport reassignFutureBookings(UUID vehicleId, String reason, Instant requestedAt);
}

public record ReassignmentReport(UUID vehicleId, List<Outcome> outcomes) {
    public record Outcome(UUID bookingId, Kind kind, UUID newVehicleId /* null unless MOVED */) {}
    public enum Kind { MOVED, NO_EQUIVALENT_NOTIFIED, SKIPPED_ALREADY_HANDLED }
}
```

## Draft rules (sources in brackets)

1. **Which bookings:** "future" bookings per [Q5] (recommended: Confirmed and not started).
2. **How the move is done:** an **in-place vehicle swap** on the existing booking. The id, user, department and interval are unchanged. It is not a cancel-and-rebook, because a rebook would re-count the department quota and could fail when a quota was lowered after booking (BR2 keeps existing bookings).
3. **Equivalent vehicle:** D-17 [tier b, pending confirmation in Q2]: "same organization, hub and type, allowed for the department, active and not in maintenance; ranked as in BR20" (most slack after the previous booking, then highest battery, then a deterministic tie-break as WW-30 defines).
   - "Hub" needs WW-105's `currentHub`.
   - "Allowed for the department" needs WW-23's eligibility.
4. **No overlap:** the target must be free for the whole interval, including the turnaround buffer (BR1/BR22; the ADR 0003 exclusion constraint is the final guard).
5. **Concurrency:** lock the target vehicle row, then re-check `active` and state under the lock (ADR 0003). On a lost race, try the next candidate.
6. **No candidate:** outcome `NO_EQUIVALENT_NOTIFIED`. The owner gets one in-app notice [Q4]. The booking's fate is [Q3].
7. **When the move succeeds:** no notice (ADR 0013, Jira AC3).
8. **Tenancy:** runs in system scope (like `SystemFleetApi`, ADR 0016), but candidates are restricted to the booking's organization (D-17 "same organization", BR17).

## Interaction with D-04 (mention only)

For a blocking fault during a trip, *when* this runs (at the fault or at the return) is PR #80 review point 4 (Q14). The operation does not depend on that choice.
