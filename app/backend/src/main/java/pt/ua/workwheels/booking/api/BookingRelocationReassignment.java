package pt.ua.workwheels.booking.api;

import java.time.Instant;
import java.util.UUID;

/** Booking-side operations used by maintenance when a vehicle relocation starts. */
public interface BookingRelocationReassignment {
    /**
     * Reassigns every live confirmed booking on the vehicle in the caller's transaction.
     * Implementations must throw if any booking cannot move, so the caller can roll back the
     * booking updates and relocation start atomically.
     *
     * @throws BookingsPreventRelocationException when any booking cannot be moved or a new booking
     *     is detected while acquiring vehicle locks
     */
    int reassignAllForRelocation(UUID organizationId, UUID vehicleId, Instant at);
}
