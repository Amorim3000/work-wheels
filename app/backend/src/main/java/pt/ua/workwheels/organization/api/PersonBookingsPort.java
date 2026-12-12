package pt.ua.workwheels.organization.api;

/**
 * Port declared by organization (WW-86 and WW-22) and implemented by booking (WW-30/WW-31/WW-87):
 * the booking effects of removing EMPLOYEE (DEC-10, Pending PO approval) and of deactivation
 * (D-10). Organization never imports booking (Table 4.4). Both methods run in the caller's
 * transaction (Propagation.MANDATORY) after the account and organization locks (XD-17).
 *
 * <p>No implementation exists until the booking module does. Without one, no booking can exist, so
 * nothing is cancelled; {@code ArchitectureTest} fails as soon as booking classes exist without an
 * implementation of this port.
 */
public interface PersonBookingsPort {
    /** A trip of this person is in progress (WW-87). */
    boolean hasActiveTrip(String subject);

    /**
     * Cancels, free of charge, every booking of this person not yet started (future and in the open
     * start window, without a trip), releasing quota (WW-31). Returns how many were cancelled.
     */
    int cancelBookingsWithoutTrip(String subject);
}
