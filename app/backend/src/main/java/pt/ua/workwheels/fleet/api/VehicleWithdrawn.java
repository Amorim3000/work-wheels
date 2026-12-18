package pt.ua.workwheels.fleet.api;

import java.time.Instant;
import java.util.UUID;

/**
 * C2: a vehicle can no longer serve bookings that have not started. Published only after the fleet
 * transaction commits. The event is not the guarantee: the durable record is the vehicle's state
 * and the history entry with the same version, which a recovery sweep reads (FR-018).
 *
 * <p>Listen with {@code @TransactionalEventListener}; a listener that writes must open its own
 * transaction ({@code REQUIRES_NEW}), because the publishing one has already committed.
 *
 * @param organizationId at the time of the change; null when unallocated
 * @param vehicleVersion the version after the change: an unambiguous transition id
 */
public record VehicleWithdrawn(
        UUID vehicleId,
        UUID organizationId,
        Reason reason,
        Instant occurredAt,
        long vehicleVersion) {
    /** BLOCKED: a blocking fault put the vehicle in maintenance (WW-32, WW-28). */
    public enum Reason {
        DEACTIVATED,
        RETIRED,
        BLOCKED
    }
}
