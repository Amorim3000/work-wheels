package pt.ua.workwheels.maintenance.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** Port. The database, not the caller, decides uniqueness of unresolved tickets (BR6). */
public interface TicketRepository {
    Optional<Ticket> findUnresolved(UUID vehicleId, String faultCategory);

    /**
     * Throws {@link UnresolvedTicketExistsException} when the unique index refuses the row. Also
     * records the {@code OPENED} history row ({@link TicketEvent#opening}), in the same
     * transaction.
     */
    Ticket insert(Ticket ticket);

    Optional<Ticket> findById(UUID id);

    /**
     * Optimistic: throws {@link TicketVersionConflictException} when the stored version differs.
     * Records {@code change} as the history row of the version it produces, in the same
     * transaction, so a change is never stored without its history (WW-35 AC5) and a version is
     * never described twice (AC4).
     */
    Ticket update(Ticket ticket, TicketChange change);

    /**
     * The history of a ticket in the order of its versions (the order the changes were committed).
     */
    List<TicketEvent> history(UUID ticketId);

    /**
     * Runs {@code work} in one transaction that holds the vehicle's maintenance lock. Every insert
     * and update of a ticket of that vehicle takes the same lock, so work done inside commits or
     * rolls back as a whole and is never interleaved with another ticket write of that vehicle:
     * opening a ticket reads the vehicle, stores the ticket and blocks the vehicle (W116-F-26,
     * decision E6), and a decision such as "no other blocking ticket remains" cannot be overtaken
     * by a ticket written meanwhile (W35-D8). Nested calls join the same transaction.
     */
    <T> T withVehicleLock(UUID vehicleId, Supplier<T> work);

    List<Ticket> findAllUnresolved();

    /** Unresolved tickets whose assignee is this subject; the technician's own list (BR17). */
    List<Ticket> findUnresolvedAssignedTo(String subject);

    boolean existsUnresolvedBlocking(UUID vehicleId);

    /**
     * Every ticket of the vehicle that blocks now, with its resolution time from the history and
     * whether telemetry opened or raised it (W35-D6). A few rows per vehicle.
     */
    List<BlockingSpan> blockingSpans(UUID vehicleId);
}
