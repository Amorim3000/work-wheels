package pt.ua.workwheels.maintenance.api;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * The only way other modules reach maintenance. Opening tickets from telemetry (WW-28) and employee
 * reports (WW-32) will be added here when those stories need it.
 */
public interface MaintenanceApi {
    /**
     * True while the vehicle has an unresolved blocking ticket: trip end (WW-88) uses it to decide
     * whether the vehicle goes to maintenance after the return, and ticket resolution (WW-35) uses
     * it before releasing the vehicle (BR18).
     */
    boolean hasUnresolvedBlockingTicket(UUID vehicleId);

    /**
     * WW-118 FR-005: opens the RECOVERY ticket of an overdue trip (system actor, P1, blocking, SLA
     * from ticket creation), correlated by trip id. Once per trip: false when the trip already has
     * one, resolved or not, so a retried job never opens a second ticket.
     */
    boolean openRecoveryTicket(UUID vehicleId, UUID tripId);

    /**
     * WW-118 R-4: when the trip's user first reported a fault of the vehicle at or after {@code
     * from} (the WW-32 report opens a REPAIR ticket created by the reporter).
     */
    Optional<Instant> firstFaultReportedBy(UUID vehicleId, String subject, Instant from);

    /**
     * WW-118 Q-03: the user returned an overdue trip, so its RECOVERY ticket is resolved, with the
     * returning user in its history. Called after the vehicle is parked, in the same transaction.
     * False when there is none.
     */
    boolean closeRecoveryTicketOnReturn(UUID tripId, String returnedBy);

    /**
     * WW-118 Q-03: like {@link #hasUnresolvedBlockingTicket}, ignoring the RECOVERY ticket of the
     * trip being returned, which the return itself resolves.
     */
    boolean hasUnresolvedBlockingTicketOtherThanRecoveryOf(UUID vehicleId, UUID tripId);
}
