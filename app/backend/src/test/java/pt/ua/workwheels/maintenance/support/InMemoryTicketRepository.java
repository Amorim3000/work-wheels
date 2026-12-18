package pt.ua.workwheels.maintenance.support;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import pt.ua.workwheels.maintenance.domain.BlockingSpan;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketChange;
import pt.ua.workwheels.maintenance.domain.TicketEvent;
import pt.ua.workwheels.maintenance.domain.TicketEventType;
import pt.ua.workwheels.maintenance.domain.TicketRepository;
import pt.ua.workwheels.maintenance.domain.TicketStatus;
import pt.ua.workwheels.maintenance.domain.TicketVersionConflictException;
import pt.ua.workwheels.maintenance.domain.UnresolvedTicketExistsException;

/**
 * In-memory port with the semantics the database gives the real adapter: one unresolved ticket per
 * vehicle and fault category, an optimistic version check on update, and one history row per
 * version (WW-35), written with the change. {@link #update(Ticket)} stays public so tests can seed
 * a state or simulate a concurrent writer; {@link #update(Ticket, TicketChange)} goes through it.
 * {@link #withVehicleLock} is a transaction: one at a time, and every ticket and history row
 * written inside it is undone when it ends with an exception (W116-F-26, decision E6).
 */
public class InMemoryTicketRepository implements TicketRepository {
    private final List<Ticket> rows = new ArrayList<>();
    private final List<TicketEvent> events = new ArrayList<>();
    private final ReentrantLock transaction = new ReentrantLock();
    private int transactionsRun;
    private List<Ticket> rowsBefore = List.of();
    private List<TicketEvent> eventsBefore = List.of();

    /** How many outermost {@link #withVehicleLock} transactions ran (committed or rolled back). */
    public synchronized int transactionsRun() {
        return transactionsRun;
    }

    /** True on a thread that is inside {@link #withVehicleLock}. */
    public boolean inTransaction() {
        return transaction.isHeldByCurrentThread();
    }

    @Override
    public <T> T withVehicleLock(UUID vehicleId, Supplier<T> work) {
        transaction.lock();
        try {
            if (transaction.getHoldCount() > 1) {
                return work.get(); // nested: joins the outer transaction
            }
            synchronized (this) {
                rowsBefore = new ArrayList<>(rows);
                eventsBefore = new ArrayList<>(events);
                transactionsRun++;
            }
            try {
                return work.get();
            } catch (RuntimeException e) {
                synchronized (this) {
                    rows.clear();
                    rows.addAll(rowsBefore);
                    events.clear();
                    events.addAll(eventsBefore);
                }
                throw e;
            }
        } finally {
            transaction.unlock();
        }
    }

    /**
     * For test doubles that simulate another request: {@code write} is committed by that other
     * transaction, so a rollback of the current one keeps it. Call it before the current
     * transaction writes anything itself.
     */
    protected synchronized void committedByAnotherTransaction(Runnable write) {
        write.run();
        if (transaction.isHeldByCurrentThread()) {
            rowsBefore = new ArrayList<>(rows);
            eventsBefore = new ArrayList<>(events);
        }
    }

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
        events.add(TicketEvent.of(ticket, TicketEvent.opening(ticket)));
        return ticket;
    }

    @Override
    public synchronized Optional<Ticket> findById(UUID id) {
        return rows.stream().filter(t -> t.id().equals(id)).findFirst();
    }

    @Override
    public synchronized Ticket update(Ticket ticket, TicketChange change) {
        Ticket saved = update(ticket);
        if (events.stream()
                .anyMatch(e ->
                        e.ticketId().equals(saved.id()) && e.ticketVersion() == saved.version())) {
            throw new IllegalStateException("the database's unique (ticket_id, ticket_version)");
        }
        events.add(TicketEvent.of(saved, change));
        return saved;
    }

    @Override
    public synchronized List<TicketEvent> history(UUID ticketId) {
        return events.stream()
                .filter(e -> e.ticketId().equals(ticketId))
                .sorted(Comparator.comparingLong(TicketEvent::ticketVersion))
                .toList();
    }

    /** Every history row of every ticket, in the order written. */
    public synchronized List<TicketEvent> allEvents() {
        return List.copyOf(events);
    }

    /** Seeds or overwrites a state without a history row (test set-up and simulated writers). */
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

    @Override
    public synchronized List<BlockingSpan> blockingSpans(UUID vehicleId) {
        return rows.stream()
                .filter(t -> t.vehicleId().equals(vehicleId) && t.blocking())
                .map(t ->
                        new BlockingSpan(
                                t.createdAt(),
                                events.stream()
                                        .filter(e ->
                                                e.ticketId().equals(t.id())
                                                        && e.type() == TicketEventType.RESOLVED)
                                        .map(TicketEvent::occurredAt)
                                        .max(Comparator.naturalOrder())
                                        .orElse(null),
                                BlockingSpan.TELEMETRY_ACTOR.equals(t.createdBy())
                                        || events.stream()
                                                .anyMatch(e ->
                                                        e.ticketId().equals(t.id())
                                                                && BlockingSpan.TELEMETRY_ACTOR
                                                                        .equals(e.actor()))))
                .toList();
    }
}
