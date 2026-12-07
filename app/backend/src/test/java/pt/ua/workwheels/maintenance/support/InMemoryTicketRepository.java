package pt.ua.workwheels.maintenance.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketRepository;
import pt.ua.workwheels.maintenance.domain.TicketStatus;
import pt.ua.workwheels.maintenance.domain.TicketVersionConflictException;
import pt.ua.workwheels.maintenance.domain.UnresolvedTicketExistsException;

/**
 * In-memory port with the semantics the database gives the real adapter: one unresolved ticket per
 * vehicle and fault category, and an optimistic version check on update.
 */
public class InMemoryTicketRepository implements TicketRepository {
    private final List<Ticket> rows = new ArrayList<>();

    public synchronized int size() {
        return rows.size();
    }

    @Override
    public synchronized Optional<Ticket> findUnresolved(UUID vehicleId, String faultCategory) {
        return rows.stream()
                .filter(t -> t.vehicleId().equals(vehicleId))
                .filter(t -> t.faultCategory().equals(faultCategory))
                .filter(Ticket::isUnresolved)
                .findFirst();
    }

    @Override
    public synchronized Ticket insert(Ticket ticket) {
        if (findUnresolved(ticket.vehicleId(), ticket.faultCategory()).isPresent()) {
            throw new UnresolvedTicketExistsException();
        }
        rows.add(ticket);
        return ticket;
    }

    @Override
    public synchronized Optional<Ticket> findById(UUID id) {
        return rows.stream().filter(t -> t.id().equals(id)).findFirst();
    }

    @Override
    public synchronized Ticket update(Ticket ticket) {
        Ticket stored = findById(ticket.id()).orElseThrow();
        if (stored.version() != ticket.version()) {
            throw new TicketVersionConflictException(stored.version());
        }
        Ticket next =
                new Ticket(
                        ticket.id(),
                        ticket.vehicleId(),
                        ticket.organizationId(),
                        ticket.kind(),
                        ticket.priority(),
                        ticket.blocking(),
                        ticket.faultCategory(),
                        ticket.description(),
                        ticket.status(),
                        ticket.assigneeSubject(),
                        ticket.createdAt(),
                        ticket.deadline(),
                        ticket.createdBy(),
                        ticket.version() + 1);
        rows.set(rows.indexOf(stored), next);
        return next;
    }

    @Override
    public synchronized List<Ticket> findAllUnresolved() {
        return rows.stream().filter(t -> t.status() != TicketStatus.RESOLVED).toList();
    }

    @Override
    public synchronized List<Ticket> findUnresolvedAssignedTo(String subject) {
        return rows.stream()
                .filter(Ticket::isUnresolved)
                .filter(t -> subject.equals(t.assigneeSubject()))
                .toList();
    }

    @Override
    public synchronized boolean existsUnresolvedBlocking(UUID vehicleId) {
        return rows.stream()
                .anyMatch(t -> t.vehicleId().equals(vehicleId) && t.isUnresolvedBlocking());
    }
}
