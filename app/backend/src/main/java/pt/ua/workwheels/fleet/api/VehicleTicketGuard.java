package pt.ua.workwheels.fleet.api;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * Decision E1 (WW-153): how fleet asks about tickets without depending on maintenance, which
 * implements it. Runs in the caller's transaction and holds the vehicles' maintenance locks until
 * it ends, so no ticket write can happen between this answer and the change it protects. Call it
 * before locking any vehicle row (XD-17).
 */
public interface VehicleTicketGuard {
    /** The vehicles, of those asked about, that have a ticket not resolved. */
    Set<UUID> lockAndFindWithUnresolvedTickets(Collection<UUID> vehicleIds);
}
