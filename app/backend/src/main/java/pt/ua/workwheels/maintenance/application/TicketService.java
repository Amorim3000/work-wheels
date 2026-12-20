package pt.ua.workwheels.maintenance.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.MaintenanceChange;
import pt.ua.workwheels.fleet.api.VehicleSnapshot;
import pt.ua.workwheels.maintenance.api.TicketSummary;
import pt.ua.workwheels.maintenance.api.TicketSummaryQuery;
import pt.ua.workwheels.maintenance.domain.FieldError;
import pt.ua.workwheels.maintenance.domain.NotATechnicianException;
import pt.ua.workwheels.maintenance.domain.SlaPolicy;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketChange;
import pt.ua.workwheels.maintenance.domain.TicketEventType;
import pt.ua.workwheels.maintenance.domain.TicketKind;
import pt.ua.workwheels.maintenance.domain.TicketNotFoundException;
import pt.ua.workwheels.maintenance.domain.TicketOrder;
import pt.ua.workwheels.maintenance.domain.TicketRepository;
import pt.ua.workwheels.maintenance.domain.TicketStatus;
import pt.ua.workwheels.maintenance.domain.TicketValidationException;
import pt.ua.workwheels.maintenance.domain.TicketVehicleNotFoundException;
import pt.ua.workwheels.maintenance.domain.TicketVersionConflictException;
import pt.ua.workwheels.maintenance.domain.UnresolvedTicketExistsException;
import pt.ua.workwheels.maintenance.domain.VehicleRetiredException;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.Role;
import pt.ua.workwheels.telemetry.api.FaultCategories;

/**
 * Opens and assigns tickets.
 *
 * <p>Opening is one transaction holding the vehicle's maintenance lock (W116-F-26, decision E6 in
 * the WW-153 register): lock, then read the vehicle with its row locked (organization and {@code
 * RETIRED} as they are now, not as they were before the lock), then store or escalate the ticket,
 * then block the vehicle. Either all of it commits or none of it, so a blocking ticket never exists
 * on a vehicle that is still available, and a ticket opened while the vehicle changes organization
 * (WW-13 takes the same lock first) carries the organization that holds at commit. Concurrent opens
 * of one vehicle wait for each other, and the later one finds the earlier one's ticket. The unique
 * index (BR6) stays as the backstop: if it ever refuses the insert, that transaction is gone, and
 * the request is answered from the winner's ticket in a new one, never with an error.
 */
public class TicketService implements TicketSummaryQuery {
    private static final int ESCALATION_ATTEMPTS = 3;

    private final TicketRepository tickets;
    private final FleetApi fleet;
    private final MembershipService memberships;
    private final Clock clock;
    private final SlaPolicy sla;
    private final double nearDeadlineFraction;
    private final RecoveryTicketStore recoveries;

    public TicketService(
            TicketRepository tickets,
            FleetApi fleet,
            MembershipService memberships,
            Clock clock,
            SlaPolicy sla,
            double nearDeadlineFraction) {
        this(tickets, fleet, memberships, clock, sla, nearDeadlineFraction, null);
    }

    /** With {@code recoveries}, each view carries the overdue trip of its recovery ticket. */
    public TicketService(
            TicketRepository tickets,
            FleetApi fleet,
            MembershipService memberships,
            Clock clock,
            SlaPolicy sla,
            double nearDeadlineFraction,
            RecoveryTicketStore recoveries) {
        this.recoveries = recoveries;
        this.tickets = tickets;
        this.fleet = fleet;
        this.memberships = memberships;
        this.clock = clock;
        this.sla = sla;
        SlaPolicy.requireValidFraction(nearDeadlineFraction);
        this.nearDeadlineFraction = nearDeadlineFraction;
    }

    public OpenResult open(OpenTicketCommand command) {
        try {
            return tickets.withVehicleLock(command.vehicleId(), () -> openLocked(command));
        } catch (UnresolvedTicketExistsException lostRace) {
            // Only a writer that skipped the lock can get here; the failed transaction rolled back.
            return tickets.withVehicleLock(
                    command.vehicleId(),
                    () -> {
                        VehicleSnapshot vehicle = lockedVehicle(command);
                        Ticket candidate = validated(command, vehicle);
                        Ticket winner =
                                tickets.findUnresolved(
                                                candidate.vehicleId(), candidate.faultCategory())
                                        .orElseThrow(() -> lostRace);
                        return existing(winner, candidate, vehicle);
                    });
        }
    }

    /** Inside the vehicle's maintenance lock and transaction (see the class comment). */
    private OpenResult openLocked(OpenTicketCommand command) {
        VehicleSnapshot vehicle = lockedVehicle(command);
        Ticket candidate = validated(command, vehicle);
        Optional<Ticket> existing =
                tickets.findUnresolved(candidate.vehicleId(), candidate.faultCategory());
        if (existing.isPresent()) {
            return existing(existing.get(), candidate, vehicle);
        }
        Ticket stored = tickets.insert(candidate);
        applyBlock(stored, vehicle, command.createdBy());
        return new OpenResult(stored, true, false);
    }

    /** The vehicle as it is under the lock: its row stays locked until the transaction ends. */
    private VehicleSnapshot lockedVehicle(OpenTicketCommand command) {
        VehicleSnapshot vehicle =
                fleet.findByIdForUpdate(command.vehicleId())
                        .orElseThrow(TicketVehicleNotFoundException::new);
        if ("RETIRED".equals(vehicle.state())) {
            throw new VehicleRetiredException();
        }
        return vehicle;
    }

    /**
     * The technician must hold the TECHNICIAN role in the operator organization. The version makes
     * concurrent edits visible; a retry of an assignment that already took effect (same technician)
     * is answered with the current ticket instead of a conflict, so a lost response can be repeated
     * safely. {@code actor} (the operator) is recorded in the ticket's history (WW-35).
     */
    public Ticket assign(UUID ticketId, String technician, long expectedVersion, String actor) {
        if (technician == null || technician.isBlank()) {
            throw new TicketValidationException(
                    List.of(new FieldError("technician", "must not be blank")));
        }
        Ticket current = tickets.findById(ticketId).orElseThrow(TicketNotFoundException::new);
        if (current.version() != expectedVersion) {
            if (technician.equals(current.assigneeSubject())
                    && current.status() == TicketStatus.ASSIGNED) {
                return current;
            }
            throw new TicketVersionConflictException(current.version());
        }
        if (memberships.findOperatorMembersByRole(Role.TECHNICIAN).stream()
                .noneMatch(m -> technician.equals(m.subject()))) {
            throw new NotATechnicianException();
        }
        Ticket assigned = current.assignTo(technician);
        if (assigned == current) {
            return current;
        }
        try {
            return tickets.update(
                    assigned,
                    new TicketChange(
                            TicketEventType.ASSIGNED, current.status(), actor, clock.instant()));
        } catch (TicketVersionConflictException lostRace) {
            // An identical request that committed first makes this one a repeat, not a conflict.
            Ticket now = tickets.findById(ticketId).orElseThrow(TicketNotFoundException::new);
            if (technician.equals(now.assigneeSubject()) && now.status() == TicketStatus.ASSIGNED) {
                return now;
            }
            throw lostRace;
        }
    }

    /** Unresolved tickets, most urgent first: priority, then earliest deadline, then id. */
    public List<TicketView> listUnresolved() {
        Instant now = clock.instant();
        List<Ticket> unresolved = new ArrayList<>(tickets.findAllUnresolved());
        unresolved.sort(TicketOrder.forTechnician());
        Map<UUID, String> identifiers = new HashMap<>();
        Map<UUID, UUID> trips = tripsOf(unresolved.stream().map(Ticket::id).toList());
        return unresolved.stream()
                .map(t ->
                        viewOf(
                                t,
                                identifiers.computeIfAbsent(t.vehicleId(), this::identifierOf),
                                now,
                                trips.get(t.id())))
                .toList();
    }

    /**
     * WW-240: one ticket as the operator list would show it now, for the answers to open, assign
     * and status change, so every answer carries the same vehicle identifier, time left and
     * highlight as {@link #listUnresolved()}.
     */
    public TicketView view(Ticket ticket) {
        return viewOf(
                ticket,
                identifierOf(ticket.vehicleId()),
                clock.instant(),
                tripsOf(List.of(ticket.id())).get(ticket.id()));
    }

    private Map<UUID, UUID> tripsOf(List<UUID> ticketIds) {
        return recoveries == null || ticketIds.isEmpty() ? Map.of() : recoveries.tripsOf(ticketIds);
    }

    private TicketView viewOf(Ticket t, String identifier, Instant now, UUID tripId) {
        return new TicketView(
                t, identifier, Duration.between(now, t.deadline()), isNearDeadline(t, now), tripId);
    }

    private String identifierOf(UUID vehicleId) {
        return fleet.findById(vehicleId).map(VehicleSnapshot::identifier).orElse(null);
    }

    /**
     * WW-26 ticket panel (W26-D1, W26-D2): every unresolved ticket, the unassigned ones, and every
     * unresolved ticket (Open, Assigned or In progress) within the SLA time threshold. Read with
     * one query; vehicles are not looked up.
     */
    @Override
    public TicketSummary summary() {
        Instant now = clock.instant();
        List<Ticket> unresolved = tickets.findAllUnresolved();
        return new TicketSummary(
                unresolved.size(),
                unresolved.stream().filter(t -> t.status() == TicketStatus.OPEN).count(),
                unresolved.stream().filter(t -> isWithinDeadlineThreshold(t, now)).count());
    }

    /**
     * The ticket list highlights (WW-116 D1, US3): an unassigned ticket within the SLA time
     * threshold.
     */
    private boolean isNearDeadline(Ticket t, Instant now) {
        return t.status() == TicketStatus.OPEN && isWithinDeadlineThreshold(t, now);
    }

    /**
     * The one time rule shared by the list and the dashboard (WW-116 D1, W26-D1): time left at most
     * {@code nearDeadlineFraction} of the SLA window of the ticket's current priority, overdue
     * included, so a raised ticket is measured by its new window. Says nothing about assignment.
     */
    private boolean isWithinDeadlineThreshold(Ticket t, Instant now) {
        return SlaPolicy.isNearDeadline(
                t.deadline().minus(sla.window(t.priority())),
                t.deadline(),
                now,
                nearDeadlineFraction);
    }

    /**
     * For trip end (WW-88) and ticket resolution (WW-35): does this vehicle still have to stay out?
     */
    /** WW-118 Q-03: see {@code MaintenanceApi.closeRecoveryTicketOnReturn}. */
    public boolean closeRecoveryOnReturn(java.util.Optional<UUID> ticketId, String returnedBy) {
        if (ticketId.isEmpty()) return false;
        Ticket ticket = tickets.findById(ticketId.get()).orElse(null);
        if (ticket == null || !ticket.isUnresolved()) return false;
        var transition = ticket.closeOnReturn(returnedBy, clock.instant());
        tickets.update(transition.ticket(), transition.change());
        return true;
    }

    public boolean hasUnresolvedBlockingTicket(UUID vehicleId) {
        return tickets.existsUnresolvedBlocking(vehicleId);
    }

    private Ticket validated(OpenTicketCommand command, VehicleSnapshot vehicle) {
        List<FieldError> errors = new ArrayList<>();
        Ticket candidate = null;
        try {
            candidate =
                    Ticket.open(
                            vehicle.id(),
                            vehicle.organizationId(),
                            command.kind(),
                            command.priority(),
                            command.blocking(),
                            command.faultCategory(),
                            command.description(),
                            command.createdBy(),
                            clock.instant(),
                            sla);
        } catch (TicketValidationException e) {
            errors.addAll(e.fields());
        }
        boolean kindValid = errors.stream().noneMatch(f -> f.field().equals("kind"));
        boolean categoryPresent = errors.stream().noneMatch(f -> f.field().equals("faultCategory"));
        if (kindValid && categoryPresent && !categoryAccepted(command)) {
            errors.add(
                    new FieldError(
                            "faultCategory",
                            "must be a catalogue category, or the kind itself for a relocation or recovery"));
        }
        if (!errors.isEmpty()) {
            throw new TicketValidationException(errors);
        }
        return candidate;
    }

    /**
     * D3: a repair uses the telemetry catalogue; a relocation or recovery uses its kind as
     * category.
     */
    private static boolean categoryAccepted(OpenTicketCommand command) {
        String category = command.faultCategory().strip();
        return "REPAIR".equals(command.kind())
                ? FaultCategories.isKnownCategory(category)
                : category.equals(command.kind());
    }

    /**
     * D8: the stored ticket is returned; when the repeated request is stricter (a more urgent
     * priority, or blocking where the ticket is not) the ticket is first raised to it. A concurrent
     * change of the ticket (for example an assignment) changes its version, so the update is
     * retried on the fresh ticket. If it still cannot be stored, or the ticket was resolved
     * meanwhile, the request fails with a retryable conflict: it must never be answered as a
     * success that dropped the stricter request.
     */
    private OpenResult existing(Ticket stored, Ticket asked, VehicleSnapshot vehicle) {
        if (recoveries != null && stored.kind() == TicketKind.REPAIR) {
            // R-4, Q-05: the deduplicated report still counts as this user's fault report.
            recoveries.recordReport(
                    stored.id(), asked.vehicleId(), asked.createdBy(), clock.instant());
        }
        Ticket current = stored;
        for (int attempt = 0; attempt < ESCALATION_ATTEMPTS; attempt++) {
            Instant now = clock.instant();
            Ticket raised = current.escalate(asked.priority(), asked.blocking(), now, sla);
            if (raised == current) {
                applyBlock(current, vehicle, asked.createdBy());
                return new OpenResult(current, false, false);
            }
            try {
                Ticket saved =
                        tickets.update(
                                raised,
                                new TicketChange(
                                        TicketEventType.ESCALATED,
                                        current.status(),
                                        asked.createdBy(),
                                        now));
                applyBlock(saved, vehicle, asked.createdBy());
                return new OpenResult(saved, false, true);
            } catch (TicketVersionConflictException conflict) {
                current =
                        tickets.findUnresolved(asked.vehicleId(), asked.faultCategory())
                                .orElseThrow(UnresolvedTicketExistsException::new);
            }
        }
        throw new TicketVersionConflictException(current.version());
    }

    /**
     * BR18 and decision D2 (WW-107 D-04): a blocking ticket takes an available or reserved vehicle
     * out of service. A vehicle in use is left alone so the trip is not interrupted; the trip-end
     * flow asks {@link #hasUnresolvedBlockingTicket} afterwards. The move is the fleet's guarded
     * operation, which decides on the state itself; it runs in the open's transaction, on the row
     * that transaction already locked. Idempotent.
     */
    private void applyBlock(Ticket ticket, VehicleSnapshot vehicle, String requester) {
        if (ticket.blocking()) {
            // No filter on the snapshot here: the guarded move reads the state itself and leaves
            // IN_USE, MAINTENANCE and RETIRED vehicles alone.
            // Telemetry's tickets have no person behind them: the history records the system.
            String actor =
                    TelemetryFaultTickets.CREATED_BY.equals(requester)
                                    || SystemMaintenanceApi.RECOVERY_ACTOR.equals(requester)
                            ? null
                            : requester;
            fleet.markUnderMaintenanceUnlessInUse(
                    vehicle.id(), new MaintenanceChange(ticket.id(), actor));
        }
    }
}
