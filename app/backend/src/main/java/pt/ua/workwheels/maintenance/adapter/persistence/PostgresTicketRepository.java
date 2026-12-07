package pt.ua.workwheels.maintenance.adapter.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Repository;
import pt.ua.workwheels.maintenance.domain.Priority;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketKind;
import pt.ua.workwheels.maintenance.domain.TicketNotFoundException;
import pt.ua.workwheels.maintenance.domain.TicketRepository;
import pt.ua.workwheels.maintenance.domain.TicketStatus;
import pt.ua.workwheels.maintenance.domain.TicketVersionConflictException;
import pt.ua.workwheels.maintenance.domain.UnresolvedTicketExistsException;

@Repository
class PostgresTicketRepository implements TicketRepository {
    private static final String UNRESOLVED_INDEX = "uq_ticket_unresolved";
    private final TicketJpaRepository jpa;

    PostgresTicketRepository(TicketJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public Optional<Ticket> findUnresolved(UUID vehicleId, String faultCategory) {
        return jpa.findUnresolved(vehicleId, faultCategory).map(PostgresTicketRepository::toDomain);
    }

    @Override
    public Ticket insert(Ticket ticket) {
        TicketEntity entity = new TicketEntity();
        entity.setId(ticket.id());
        entity.setVehicleId(ticket.vehicleId());
        entity.setOrganizationId(ticket.organizationId());
        entity.setKind(ticket.kind().name());
        entity.setPriority(ticket.priority().name());
        entity.setBlocking(ticket.blocking());
        entity.setFaultCategory(ticket.faultCategory());
        entity.setDescription(ticket.description());
        entity.setCreatedAt(ticket.createdAt());
        entity.setDeadline(ticket.deadline());
        entity.setCreatedBy(ticket.createdBy());
        copyMutable(ticket, entity);
        try {
            // The partial unique index is the only authority on BR6: no check-then-insert race.
            return toDomain(jpa.saveAndFlush(entity));
        } catch (DataIntegrityViolationException e) {
            if (e.getCause() instanceof ConstraintViolationException violation
                    && UNRESOLVED_INDEX.equals(violation.getConstraintName())) {
                throw new UnresolvedTicketExistsException();
            }
            throw e;
        }
    }

    @Override
    public Optional<Ticket> findById(UUID id) {
        return jpa.findById(id).map(PostgresTicketRepository::toDomain);
    }

    @Override
    public Ticket update(Ticket ticket) {
        TicketEntity entity = jpa.findById(ticket.id()).orElseThrow(TicketNotFoundException::new);
        if (entity.getVersion() != ticket.version()) {
            throw new TicketVersionConflictException(entity.getVersion());
        }
        copyMutable(ticket, entity);
        try {
            return toDomain(jpa.saveAndFlush(entity));
        } catch (OptimisticLockingFailureException e) {
            long stored =
                    jpa.findById(ticket.id())
                            .map(TicketEntity::getVersion)
                            .orElse(ticket.version() + 1);
            throw new TicketVersionConflictException(stored);
        }
    }

    @Override
    public List<Ticket> findAllUnresolved() {
        return jpa.findAllUnresolved().stream().map(PostgresTicketRepository::toDomain).toList();
    }

    @Override
    public List<Ticket> findUnresolvedAssignedTo(String subject) {
        return jpa.findUnresolvedAssignedTo(subject).stream()
                .map(PostgresTicketRepository::toDomain)
                .toList();
    }

    @Override
    public boolean existsUnresolvedBlocking(UUID vehicleId) {
        return jpa.existsUnresolvedBlocking(vehicleId);
    }

    private static void copyMutable(Ticket ticket, TicketEntity entity) {
        entity.setStatus(ticket.status().name());
        entity.setAssigneeSubject(ticket.assigneeSubject());
        entity.setPriority(ticket.priority().name());
        entity.setBlocking(ticket.blocking());
        entity.setDeadline(ticket.deadline());
    }

    private static Ticket toDomain(TicketEntity entity) {
        return new Ticket(
                entity.getId(),
                entity.getVehicleId(),
                entity.getOrganizationId(),
                TicketKind.valueOf(entity.getKind()),
                Priority.valueOf(entity.getPriority()),
                entity.isBlocking(),
                entity.getFaultCategory(),
                entity.getDescription(),
                TicketStatus.valueOf(entity.getStatus()),
                entity.getAssigneeSubject(),
                entity.getCreatedAt(),
                entity.getDeadline(),
                entity.getCreatedBy(),
                entity.getVersion());
    }
}
