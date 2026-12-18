package pt.ua.workwheels.fleet.api;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Decision E1 (WW-153): how fleet asks about tickets without depending on maintenance, which
 * implements it. Runs in the caller's transaction and holds the vehicles' maintenance locks until
 * it ends, so no ticket write can happen between this answer and the change it protects. Call it
 * before locking any vehicle row (XD-17).
 */
public interface VehicleTicketGuard {
    /**
     * The order in which maintenance locks these vehicles; takes no lock. A caller that locks a
     * large set a few vehicles at a time (WW-13) must consume this order, so that two such callers
     * never take two locks in opposite orders.
     */
    List<UUID> inLockOrder(Collection<UUID> vehicleIds);

    /**
     * The vehicles, of those asked about, that have a ticket not resolved now; takes no lock, so
     * the answer can change. Use it to avoid locking vehicles that would be refused anyway, and
     * confirm the others with {@link #lockAndFindWithUnresolvedTickets}.
     */
    Set<UUID> findWithUnresolvedTickets(Collection<UUID> vehicleIds);

    /** The vehicles, of those asked about, that have a ticket not resolved, under their locks. */
    Set<UUID> lockAndFindWithUnresolvedTickets(Collection<UUID> vehicleIds);

    /**
     * Whether this vehicle has an open relocation ticket, under its maintenance lock (WW-33 Q12).
     */
    default boolean lockAndHasOpenRelocation(UUID vehicleId) {
        return false;
    }
}
