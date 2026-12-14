package pt.ua.workwheels.maintenance.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** Port. The database, not the caller, decides uniqueness of unresolved tickets (BR6). */
public interface TicketRepository {
    Optional<Ticket> findUnresolved(UUID vehicleId, String faultCategory);

    /** Throws {@link UnresolvedTicketExistsException} when the unique index refuses the row. */
    Ticket insert(Ticket ticket);

    Optional<Ticket> findById(UUID id);

    /**
     * Optimistic: throws {@link TicketVersionConflictException} when the stored version differs.
     */
    Ticket update(Ticket ticket);

    /**
     * Runs {@code work} in one transaction that holds the vehicle's maintenance lock. Every insert
     * and update of a ticket of that vehicle takes the same lock, so work done inside (opening a
     * ticket: read the vehicle, store the ticket, block the vehicle) is never interleaved with
     * another ticket write of that vehicle and commits or rolls back as a whole (W116-F-26,
     * decision E6). Nested calls join the same transaction.
     */
    <T> T withVehicleLock(UUID vehicleId, Supplier<T> work);

    List<Ticket> findAllUnresolved();

    /** Unresolved tickets whose assignee is this subject; the technician's own list (BR17). */
    List<Ticket> findUnresolvedAssignedTo(String subject);

    boolean existsUnresolvedBlocking(UUID vehicleId);
}
