> Status: Draft — review consolidated 2026-12-07; not approved.

# C2 — `fleet.api` vehicle withdrawn signal (owner: WW-91)

**Proposed** (Engineering recommendation; consumers' handling is a developer contract with WW-30). Decided shape in [Q13](../review-questions.md#q13-how-the-withdrawn-signal-crosses-to-booking-and-its-reliability), XD-11, XD-17.

**Purpose.** Tell other modules that a vehicle can no longer serve bookings that have not started. The signal goes out without fleet depending on them: Spec Table 4.4 lets fleet depend only on organization, while booking depends on fleet.

## Shape (in package `pt.ua.workwheels.fleet.api`)

```java
public record VehicleWithdrawn(
        UUID vehicleId,
        UUID organizationId,   // at the time of the change; null if unallocated
        Reason reason,
        Instant occurredAt,
        long vehicleVersion) { // version after the change: unambiguous transition id, same as the history entry
    public enum Reason { DEACTIVATED, RETIRED, BLOCKED }
}
```

| Reason | Emitted by | When |
| --- | --- | --- |
| `DEACTIVATED` | WW-91 | After an effective deactivation commits |
| `RETIRED` | WW-91 | After a retirement commits (reassignment on retirement: Official requirement "withdrawing"; no-candidate policy P3/A Pending PO approval) |
| `BLOCKED` | Reserved for WW-28/WW-32 | Emission and timing are theirs (D-04, Q14). WW-91 only reserves the value |

## Guarantees

- **Publication:** after the fleet transaction commits, never for a rolled-back change, a no-op repeat or a refusal.
- **Fleet transaction:** locks the vehicle only and reads no bookings (XD-17).
- **Delivery is not the guarantee:** the event is in memory. The durable record is the persisted vehicle state (`active=false` or `RETIRED`) plus the history entry with the same `vehicleVersion`. The booking-side recovery sweep (C4 rule 9) processes anything a lost event missed.
- **Idempotent and stale-safe handling:** a duplicate event, or an event older than the current vehicle state (for example after a reactivation), results in no change, because the handler re-checks under its own locks.
- **Concurrent booking:** a booking that commits after this change, on the same vehicle row lock, sees `active=false` and does not use the vehicle (FR-012; WW-30 re-checks `active` under its vehicle lock, ADR 0003).

## Consumers

- Booking (WW-30): runs the reassignment (C4) in its own transaction, binding `organizationId` as tenant context before the transaction starts (XD-16).
- No other consumer in I4.

## As implemented (2026-12-12)

- Published with Spring's `ApplicationEventPublisher` after the fleet transaction commits. Listen with `@TransactionalEventListener`; a listener that writes must open its own transaction (`REQUIRES_NEW`), because the publishing one has already committed. A failing listener is logged and does not undo the change or fail the request.
- There is **no consumer yet**: booking (WW-30) does not exist, so no booking is moved and no one is notified. The recovery sweep is also booking's and is pending.
