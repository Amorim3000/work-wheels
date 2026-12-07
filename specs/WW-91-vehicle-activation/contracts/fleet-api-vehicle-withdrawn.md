> Status: Draft for review, not approved. Prepared 2026-12-07.

# C2 — `fleet.api` vehicle withdrawn signal (owner: WW-91)

**Proposed, pending review** ([Q13](../review-questions.md#q13-how-the-withdrawn-signal-crosses-to-booking-and-its-reliability)).

**Purpose.** Tell other modules that a vehicle can no longer serve future bookings. The signal goes out without fleet depending on them: Spec Table 4.4 lets fleet depend only on organization, while booking depends on fleet.

## Shape (in package `pt.ua.workwheels.fleet.api`)

```java
public record VehicleWithdrawn(
        UUID vehicleId,
        UUID organizationId,   // at the time of the change; null if unallocated
        Reason reason,
        Instant occurredAt) {
    public enum Reason { DEACTIVATED, RETIRED, BLOCKED }
}
```

| Reason | Emitted by | When |
| --- | --- | --- |
| `DEACTIVATED` | WW-91 | After a deactivation commits |
| `RETIRED` | WW-91 | After a retirement commits, only if Q7 decides that retirement moves bookings |
| `BLOCKED` | Reserved for WW-28/WW-32 | Emission and timing are theirs (D-04, Q14). WW-91 only reserves the value |

## Guarantees

- **Delivery:** published after the fleet transaction commits, never for a rolled-back change.
- **Handler duplicates:** handlers must be idempotent; a second delivery is harmless.
- **At-least-once (proposed):** an in-memory after-commit event plus a booking-side recovery sweep. The alternative is an outbox (Q13).
- **Concurrent booking:** a booking that commits after this change, on the same vehicle row lock, sees `active=false` and does not use the vehicle (FR-012; WW-30 must re-check `active` under its vehicle lock, ADR 0003).

## Consumers

- Booking (WW-30 or per Q1): calls its reassignment (C4).
- No other consumer in I4.
