package pt.ua.workwheels.maintenance.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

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

    List<Ticket> findAllUnresolved();

    /** Unresolved tickets whose assignee is this subject; the technician's own list (BR17). */
    List<Ticket> findUnresolvedAssignedTo(String subject);

    boolean existsUnresolvedBlocking(UUID vehicleId);
}
