package pt.ua.workwheels.maintenance.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.VehicleSnapshot;
import pt.ua.workwheels.maintenance.api.TicketSummary;
import pt.ua.workwheels.maintenance.api.TicketSummaryQuery;
import pt.ua.workwheels.maintenance.domain.FieldError;
import pt.ua.workwheels.maintenance.domain.NotATechnicianException;
import pt.ua.workwheels.maintenance.domain.SlaPolicy;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketNotFoundException;
import pt.ua.workwheels.maintenance.domain.TicketPolicy;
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
 * Opens and assigns tickets. Deliberately not {@code @Transactional}: each repository call is its
 * own transaction, so when the database's unique index refuses a concurrent duplicate (BR6) the
 * loser can still read the winner's ticket instead of inheriting an aborted transaction. Opening is
 * idempotent: a retry returns the existing ticket and re-applies the vehicle block, so a failure
 * between the ticket insert and the vehicle update is repaired by the retry (the two live in
 * different modules and transactions).
 */
public class TicketService implements TicketSummaryQuery {
    private static final int ESCALATION_ATTEMPTS = 3;

    private final TicketRepository tickets;
    private final FleetApi fleet;
    private final MembershipService memberships;
    private final Clock clock;
    private final SlaPolicy sla;
    private final double nearDeadlineFraction;
    private final TicketPolicy policy;

    public TicketService(
            TicketRepository tickets,
            FleetApi fleet,
            MembershipService memberships,
            Clock clock,
            SlaPolicy sla,
            double nearDeadlineFraction) {
        this(
                tickets,
                fleet,
                memberships,
                clock,
                sla,
                nearDeadlineFraction,
                TicketPolicy.defaults());
    }

    public TicketService(
            TicketRepository tickets,
            FleetApi fleet,
            MembershipService memberships,
            Clock clock,
            SlaPolicy sla,
            double nearDeadlineFraction,
            TicketPolicy policy) {
        this.policy = policy;
        this.tickets = tickets;
        this.fleet = fleet;
        this.memberships = memberships;
        this.clock = clock;
        this.sla = sla;
        SlaPolicy.requireValidFraction(nearDeadlineFraction);
        this.nearDeadlineFraction = nearDeadlineFraction;
    }

    public OpenResult open(OpenTicketCommand command) {
        VehicleSnapshot vehicle =
                fleet.findById(command.vehicleId())
                        .orElseThrow(TicketVehicleNotFoundException::new);
        if ("RETIRED".equals(vehicle.state())) {
            throw new VehicleRetiredException();
        }
        Ticket candidate = validated(command, vehicle);

        Optional<Ticket> existing =
                tickets.findUnresolved(candidate.vehicleId(), candidate.faultCategory());
        if (existing.isPresent()) {
            return existing(existing.get(), candidate, vehicle);
        }
        try {
            Ticket stored = tickets.insert(candidate);
            applyBlock(stored, vehicle);
            return new OpenResult(stored, true, false);
        } catch (UnresolvedTicketExistsException lostRace) {
            Ticket winner =
                    tickets.findUnresolved(candidate.vehicleId(), candidate.faultCategory())
                            .orElseThrow(() -> lostRace);
            return existing(winner, candidate, vehicle);
        }
    }

    /**
     * The technician must hold the TECHNICIAN role in the operator organization. The version makes
     * concurrent edits visible; a retry of an assignment that already took effect (same technician)
     * is answered with the current ticket instead of a conflict, so a lost response can be repeated
     * safely.
     */
    public Ticket assign(UUID ticketId, String technician, long expectedVersion) {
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
            return tickets.update(assigned);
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
        unresolved.sort(
                Comparator.comparing(Ticket::priority)
                        .thenComparing(Ticket::deadline)
                        .thenComparing(Ticket::id));
        Map<UUID, String> identifiers = new HashMap<>();
        return unresolved.stream()
                .map(t -> {
                    String identifier =
                            identifiers.computeIfAbsent(
                                    t.vehicleId(),
                                    id ->
                                            fleet.findById(id)
                                                    .map(VehicleSnapshot::identifier)
                                                    .orElse(null));
                    Duration timeLeft = Duration.between(now, t.deadline());
                    return new TicketView(t, identifier, timeLeft, isNearDeadline(t, now));
                })
                .toList();
    }

    /**
     * WW-26 ticket panel (W26-D1, W26-D2): every unresolved ticket, the unassigned ones, and the
     * ones {@link #listUnresolved} highlights. Read with one query; vehicles are not looked up.
     */
    @Override
    public TicketSummary summary() {
        Instant now = clock.instant();
        List<Ticket> unresolved = tickets.findAllUnresolved();
        return new TicketSummary(
                unresolved.size(),
                unresolved.stream().filter(t -> t.status() == TicketStatus.OPEN).count(),
                unresolved.stream().filter(t -> isNearDeadline(t, now)).count());
    }

    /**
     * The one place the list and the dashboard decide "close to the deadline" (WW-116 D1, US3):
     * only an unassigned ticket is flagged, measured against the SLA window of its current priority
     * so a raised ticket is measured by its new window.
     */
    private boolean isNearDeadline(Ticket t, Instant now) {
        return t.status() == TicketStatus.OPEN
                && SlaPolicy.isNearDeadline(
                        t.deadline().minus(sla.window(t.priority())),
                        t.deadline(),
                        now,
                        nearDeadlineFraction);
    }

    /**
     * For trip end (WW-88) and ticket resolution (WW-35): does this vehicle still have to stay out?
     */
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
                            blockingFor(command),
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
     * W116-F-23: with {@code enforce-category-severity} a repair in a blocking category (brakes,
     * battery, motor, safety, unknown) always blocks, whatever the flag says (ADR 0013). By default
     * the operator's flag stands.
     */
    private boolean blockingFor(OpenTicketCommand command) {
        boolean severe =
                policy.enforceCategorySeverity()
                        && "REPAIR".equals(command.kind())
                        && command.faultCategory() != null
                        && FaultCategories.isBlockingCategory(command.faultCategory().strip());
        return command.blocking() || severe;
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
        if (policy.stricterRepeat() == TicketPolicy.StricterRepeat.KEEP_EXISTING) {
            // The first request wins; the block of an already blocking ticket is still repaired.
            applyBlock(stored, vehicle);
            return new OpenResult(stored, false, false);
        }
        Ticket current = stored;
        for (int attempt = 0; attempt < ESCALATION_ATTEMPTS; attempt++) {
            Ticket raised =
                    current.escalate(asked.priority(), asked.blocking(), clock.instant(), sla);
            if (raised == current) {
                applyBlock(current, vehicle);
                return new OpenResult(current, false, false);
            }
            try {
                Ticket saved = tickets.update(raised);
                applyBlock(saved, vehicle);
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
     * flow asks {@link #hasUnresolvedBlockingTicket} afterwards. The snapshot may be stale, so the
     * move itself is the fleet's guarded operation, which re-checks IN_USE atomically. Idempotent.
     */
    private void applyBlock(Ticket ticket, VehicleSnapshot vehicle) {
        if (ticket.blocking()) {
            // No filter on the snapshot: it may be stale in either direction. The guarded move
            // re-reads the real state and leaves IN_USE, MAINTENANCE and RETIRED vehicles alone.
            if (policy.inUseVehicle() == TicketPolicy.InUseVehicle.MOVE_NOW) {
                fleet.markUnderMaintenance(vehicle.id());
            } else {
                fleet.markUnderMaintenanceUnlessInUse(vehicle.id());
            }
        }
    }
}
