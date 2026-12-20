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
     * Keeps a fault report that was deduplicated into an existing REPAIR ticket of the vehicle, so
     * {@link #firstFaultReportedBy} still finds the reporter (R-4, Q-05).
     */
    void recordReport(UUID ticketId, UUID vehicleId, String reporter, Instant at);

    /**
     * The first fault report of {@code reporter} for the vehicle at or after {@code from}: a REPAIR
     * ticket they opened (WW-32, {@code created_by}) or one their report was deduplicated into.
     */
    Optional<Instant> firstFaultReportedBy(UUID vehicleId, String reporter, Instant from);
}
