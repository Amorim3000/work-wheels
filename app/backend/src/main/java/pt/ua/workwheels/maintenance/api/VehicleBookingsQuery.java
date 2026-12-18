package pt.ua.workwheels.maintenance.api;

import java.util.UUID;

/**
 * WW-33 (FR-008, Q2): the question maintenance asks booking before a relocation starts. The booking
 * module (WW-30) implements it; this composition has no bookings and so no implementation, and
 * there is deliberately no "always false" stand-in. {@code ArchitectureTest} fails as soon as
 * booking classes exist without one.
 *
 * <p>Called inside the start transaction, with the vehicle row already locked, so an implementation
 * must join that transaction and a booking committed earlier is seen. An implementation that cannot
 * answer throws: the start is then refused and nothing changes.
 */
public interface VehicleBookingsQuery {
    /** True while a confirmed booking assigned to the vehicle has not ended. */
    boolean hasUnfinishedBooking(UUID vehicleId);
}
