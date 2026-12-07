package pt.ua.workwheels.maintenance.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.VehicleSnapshot;
import pt.ua.workwheels.maintenance.domain.FieldError;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketEvent;
import pt.ua.workwheels.maintenance.domain.TicketNotFoundException;
import pt.ua.workwheels.maintenance.domain.TicketRepository;
import pt.ua.workwheels.maintenance.domain.TicketStatus;
import pt.ua.workwheels.maintenance.domain.TicketTransition;
import pt.ua.workwheels.maintenance.domain.TicketValidationException;
import pt.ua.workwheels.maintenance.domain.TicketVersionConflictException;
import pt.ua.workwheels.maintenance.domain.TicketWorkPolicy;
import pt.ua.workwheels.telemetry.api.FaultCategories;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

/**
 * WW-35: the assigned technician starts and resolves a ticket; every change is in the ticket's
 * history; resolving the last blocker returns the vehicle to available (BR18).
 *
 * <p>Concurrency (W35-D8): the status change, its history row and the vehicle release are one
 * transaction holding the vehicle's maintenance lock ({@link TicketRepository#withVehicleLock}),
 * which every ticket insert and update of the vehicle also takes. A blocking ticket opened or
 * escalated at the same time is therefore either visible to the "no other blocker" check or written
 * after the release, and then blocks the released vehicle itself. Telemetry is not under that lock,
 * so the fault check is repeated after the commit.
 */
public class TicketWorkService {
    private final TicketRepository tickets;
    private final FleetApi fleet;
    private final LatestTelemetryQuery telemetry;
    private final Clock clock;
    private final Duration staleAfter;
    private final TicketWorkPolicy policy;

    public TicketWorkService(
            TicketRepository tickets,
            FleetApi fleet,
            LatestTelemetryQuery telemetry,
            Clock clock,
            Duration staleAfter,
            TicketWorkPolicy policy) {
        this.tickets = tickets;
        this.fleet = fleet;
        this.telemetry = telemetry;
        this.clock = clock;
        this.staleAfter = staleAfter;
        this.policy = policy;
    }

    /**
     * Sets the caller's ticket to {@code IN_PROGRESS} or {@code RESOLVED}.
     *
     * <ul>
     *   <li>Not the caller's (another technician's, unassigned, unknown): {@link
     *       TicketNotFoundException}, nothing written.
     *   <li>Already in the requested status: a repeat (W35-D2), answered with the current ticket
     *       and no history row, whatever {@code expectedVersion} says.
     *   <li>Stale version: {@link TicketVersionConflictException}; transition not allowed: {@code
     *       TicketTransitionException}. Nothing written.
     * </ul>
     */
    public StatusChange changeStatus(
            UUID ticketId, String subject, String status, long expectedVersion) {
        TicketStatus target = parseTarget(status);
        Ticket current = mine(ticketId, subject);
        if (current.status() == target) {
            return repeat(current);
        }
        if (current.version() != expectedVersion) {
            throw new TicketVersionConflictException(current.version());
        }
        Instant now = clock.instant();
        TicketTransition transition =
                target == TicketStatus.IN_PROGRESS
                        ? current.startWork(subject, now)
                        : current.resolve(subject, now, policy.resolveFromAssigned());
        Applied applied;
        try {
            applied =
                    tickets.withVehicleLock(
                            current.vehicleId(),
                            () -> {
                                Ticket saved =
                                        tickets.update(transition.ticket(), transition.change());
                                VehicleRelease release =
                                        target == TicketStatus.RESOLVED ? release(saved) : null;
                                return new Applied(saved, release);
                            });
        } catch (TicketVersionConflictException lostRace) {
            // An identical request that committed first makes this one a repeat (AC4).
            Ticket now2 = mine(ticketId, subject);
            if (now2.status() == target) {
                return repeat(now2);
            }
            throw lostRace;
        }
        VehicleRelease release = applied.release();
        if (release == VehicleRelease.RELEASED && hasActiveBlockingFault(current.vehicleId())) {
            // A fault reported between the check and the commit: put it back, as telemetry would.
            fleet.markUnderMaintenance(current.vehicleId());
            release = VehicleRelease.KEPT_BY_FAULT;
        }
        return new StatusChange(
                applied.ticket(),
                TicketEvent.of(applied.ticket(), transition.change()),
                release,
                fleet.findById(current.vehicleId()).orElse(null));
    }

    /** The history of the caller's ticket (W35-D9); not theirs is "not found". */
    public List<TicketEvent> historyFor(UUID ticketId, String subject) {
        mine(ticketId, subject);
        return tickets.history(ticketId);
    }

    /** The history of any ticket the operator can see (row-level security applies). */
    public List<TicketEvent> history(UUID ticketId) {
        tickets.findById(ticketId).orElseThrow(TicketNotFoundException::new);
        return tickets.history(ticketId);
    }

    /**
     * BR18 and W35-D5, inside the vehicle lock and after this ticket is stored as resolved: only a
     * blocking ticket releases, and only when no other unresolved blocking ticket and no active
     * blocking fault remain. The fleet moves only MAINTENANCE and never touches the active flag.
     */
    private VehicleRelease release(Ticket resolved) {
        if (!resolved.blocking()) {
            return VehicleRelease.NOT_BLOCKING;
        }
        if (tickets.existsUnresolvedBlocking(resolved.vehicleId())) {
            return VehicleRelease.KEPT_BY_TICKET;
        }
        if (hasActiveBlockingFault(resolved.vehicleId())) {
            return VehicleRelease.KEPT_BY_FAULT;
        }
        return fleet.releaseFromMaintenance(resolved.vehicleId())
                ? VehicleRelease.RELEASED
                : VehicleRelease.NOT_IN_MAINTENANCE;
    }

    /**
     * W35-D6: a code of the latest reading whose category blocks; an unlisted code blocks (D-12).
     * With {@code FRESH_ONLY} a reading older than the staleness limit is ignored.
     */
    private boolean hasActiveBlockingFault(UUID vehicleId) {
        Optional<LatestTelemetry> latest = telemetry.findByVehicleId(vehicleId);
        if (policy.releaseFaultReading() == TicketWorkPolicy.FaultReading.FRESH_ONLY) {
            Instant now = clock.instant();
            latest = latest.filter(l -> ReadingAge.of(l, now).compareTo(staleAfter) <= 0);
        }
        return latest.map(LatestTelemetry::faultCodes).orElse(List.of()).stream()
                .anyMatch(code -> FaultCategories.forCode(code).blocking());
    }

    private Ticket mine(UUID ticketId, String subject) {
        return tickets.findById(ticketId)
                .filter(t -> t.isAssignedTo(subject))
                .orElseThrow(TicketNotFoundException::new);
    }

    private StatusChange repeat(Ticket current) {
        VehicleSnapshot vehicle = fleet.findById(current.vehicleId()).orElse(null);
        return new StatusChange(current, null, null, vehicle);
    }

    private static TicketStatus parseTarget(String status) {
        if ("IN_PROGRESS".equals(status)) {
            return TicketStatus.IN_PROGRESS;
        }
        if ("RESOLVED".equals(status)) {
            return TicketStatus.RESOLVED;
        }
        throw new TicketValidationException(
                List.of(new FieldError("status", "must be one of [IN_PROGRESS, RESOLVED]")));
    }

    private record Applied(Ticket ticket, VehicleRelease release) {}
}
