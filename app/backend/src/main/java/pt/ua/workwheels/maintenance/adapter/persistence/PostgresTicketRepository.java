package pt.ua.workwheels.maintenance.adapter.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.maintenance.domain.BlockingSpan;
import pt.ua.workwheels.maintenance.domain.Priority;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketChange;
import pt.ua.workwheels.maintenance.domain.TicketEvent;
import pt.ua.workwheels.maintenance.domain.TicketEventType;
import pt.ua.workwheels.maintenance.domain.TicketKind;
import pt.ua.workwheels.maintenance.domain.TicketNotFoundException;
import pt.ua.workwheels.maintenance.domain.TicketRepository;
import pt.ua.workwheels.maintenance.domain.TicketStatus;
import pt.ua.workwheels.maintenance.domain.TicketVersionConflictException;
import pt.ua.workwheels.maintenance.domain.UnresolvedTicketExistsException;

/**
 * Every write runs in one transaction that first takes the vehicle's advisory lock (W116-F-26,
 * decision E6; W35-D8) and writes the history row next to the ticket (WW-35), so a change never
 * exists without its history. Inside {@link #withVehicleLock} the writes join the caller's
 * transaction.
 */
@Repository
class PostgresTicketRepository implements TicketRepository {
    private static final String UNRESOLVED_INDEX = "uq_ticket_unresolved";

    /** First key of the advisory lock: "maintenance, per vehicle" (ASCII "WWMV"). */
    static final int VEHICLE_LOCK = 0x57574D56;

    private final TicketJpaRepository jpa;
    private final TicketEventJpaRepository events;
    private final TransactionTemplate transaction;

    PostgresTicketRepository(
            TicketJpaRepository jpa,
            TicketEventJpaRepository events,
            TransactionTemplate transaction) {
        this.jpa = jpa;
        this.events = events;
        this.transaction = transaction;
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
            return transaction.execute(status -> {
                lock(ticket.vehicleId());
                Ticket saved = toDomain(jpa.saveAndFlush(entity));
                events.saveAndFlush(entityOf(TicketEvent.of(saved, TicketEvent.opening(saved))));
                return saved;
            });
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
    public Ticket update(Ticket ticket, TicketChange change) {
        try {
            return transaction.execute(status -> {
                lock(ticket.vehicleId());
                TicketEntity entity =
                        jpa.findById(ticket.id()).orElseThrow(TicketNotFoundException::new);
                if (entity.getVersion() != ticket.version()) {
                    throw new TicketVersionConflictException(entity.getVersion());
                }
                copyMutable(ticket, entity);
                Ticket saved = toDomain(jpa.saveAndFlush(entity));
                // One row per version: the unique (ticket_id, ticket_version) refuses a second.
                events.saveAndFlush(entityOf(TicketEvent.of(saved, change)));
                return saved;
            });
        } catch (OptimisticLockingFailureException e) {
            long stored =
                    jpa.findById(ticket.id())
                            .map(TicketEntity::getVersion)
                            .orElse(ticket.version() + 1);
            throw new TicketVersionConflictException(stored);
        }
    }

    @Override
    public List<TicketEvent> history(UUID ticketId) {
        return events.findByTicketIdOrderByTicketVersionAsc(ticketId).stream()
                .map(PostgresTicketRepository::toDomain)
                .toList();
    }

    @Override
    public <T> T withVehicleLock(UUID vehicleId, Supplier<T> work) {
        return transaction.execute(status -> {
            lock(vehicleId);
            return work.get();
        });
    }

    /**
     * Second key of a vehicle's advisory lock. Two vehicles can share it, so anything that takes
     * several of these locks orders them by this value (XD-17), never by vehicle id.
     */
    static int lockKey(UUID vehicleId) {
        return vehicleId.hashCode();
    }

    private void lock(UUID vehicleId) {
        jpa.lockVehicle(VEHICLE_LOCK, lockKey(vehicleId));
    }

    private static TicketEventEntity entityOf(TicketEvent event) {
        TicketEventEntity entity = new TicketEventEntity();
        entity.setId(UUID.randomUUID());
        entity.setTicketId(event.ticketId());
        entity.setTicketVersion(event.ticketVersion());
        entity.setEventType(event.type().name());
        entity.setFromStatus(event.fromStatus() == null ? null : event.fromStatus().name());
        entity.setToStatus(event.toStatus().name());
        entity.setActorSubject(event.actor());
        entity.setOccurredAt(event.occurredAt());
        entity.setAssigneeSubject(event.assigneeSubject());
        entity.setPriority(event.priority() == null ? null : event.priority().name());
        entity.setBlocking(event.blocking());
        return entity;
    }

    private static TicketEvent toDomain(TicketEventEntity entity) {
        return new TicketEvent(
                entity.getTicketId(),
                entity.getTicketVersion(),
                TicketEventType.valueOf(entity.getEventType()),
                entity.getFromStatus() == null
                        ? null
                        : TicketStatus.valueOf(entity.getFromStatus()),
                TicketStatus.valueOf(entity.getToStatus()),
                entity.getActorSubject(),
                entity.getOccurredAt(),
                entity.getAssigneeSubject(),
                entity.getPriority() == null ? null : Priority.valueOf(entity.getPriority()),
                entity.getBlocking());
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

    @Override
    public List<BlockingSpan> blockingSpans(UUID vehicleId) {
        return jpa.blockingSpans(vehicleId, BlockingSpan.TELEMETRY_ACTOR).stream()
                .map(row ->
                        new BlockingSpan(
                                instant(row[0]), instant(row[1]), Boolean.TRUE.equals(row[2])))
                .toList();
    }

    private static java.time.Instant instant(Object value) {
        return switch (value) {
            case null -> null;
            case java.time.Instant i -> i;
            case java.time.OffsetDateTime o -> o.toInstant();
            case java.sql.Timestamp t -> t.toInstant();
            default -> throw new IllegalStateException("Unexpected timestamp " + value.getClass());
        };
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
