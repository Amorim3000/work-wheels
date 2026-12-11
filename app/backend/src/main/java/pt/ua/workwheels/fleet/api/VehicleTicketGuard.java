package pt.ua.workwheels.fleet.api;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * PROTOTYPE (I4 WW-13/WW-91 port, not for merge). Owned by fleet, implemented by maintenance, so
 * fleet asks about tickets without depending on maintenance (components.md Table 4.4: maintenance
 * depends on fleet, never the reverse). Must run inside the caller's transaction and before any
 * vehicle row lock: it takes the maintenance advisory lock of every vehicle (XD-17), sorted and
 * de-duplicated by lock key, and returns the ids that still have an unresolved ticket.
 */
public interface VehicleTicketGuard {
    Set<UUID> lockAndFindWithUnresolvedTickets(Collection<UUID> vehicleIds);
}
