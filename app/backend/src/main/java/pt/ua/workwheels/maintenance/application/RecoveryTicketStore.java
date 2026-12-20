package pt.ua.workwheels.maintenance.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** WW-118: the trip correlation of RECOVERY tickets and the fault reports read for R-4. */
public interface RecoveryTicketStore {
    /** True when a RECOVERY ticket, resolved or not, was ever opened for this trip. */
    boolean existsForTrip(UUID tripId);

    /** Any unresolved blocking ticket of the vehicle other than the RECOVERY ticket of the trip. */
    boolean blockedOtherThanRecoveryOf(UUID vehicleId, UUID tripId);

    /** The unresolved RECOVERY ticket of the trip, if any. */
    Optional<UUID> unresolvedForTrip(UUID tripId);

    /**
     * Links the ticket to the trip once; a second link of the same trip is refused by the index.
     */
    void link(UUID ticketId, UUID tripId);

    /** WW-118: the trip each of these tickets is linked to, for the ones that have one. */
    java.util.Map<UUID, UUID> tripsOf(java.util.Collection<UUID> ticketIds);

    /**
     * The first REPAIR ticket opened by {@code reporter} for the vehicle at or after {@code from}
     * (the WW-32 fault report of the trip's user, whose {@code created_by} is the reporter).
     */
    Optional<Instant> firstFaultReportedBy(UUID vehicleId, String reporter, Instant from);
}
