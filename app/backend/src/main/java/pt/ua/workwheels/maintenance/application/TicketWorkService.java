package pt.ua.workwheels.maintenance.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.MaintenanceChange;
import pt.ua.workwheels.fleet.api.VehicleSnapshot;
import pt.ua.workwheels.maintenance.domain.BlockingSpan;
import pt.ua.workwheels.maintenance.domain.FieldError;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketEvent;
import pt.ua.workwheels.maintenance.domain.TicketNotFoundException;
import pt.ua.workwheels.maintenance.domain.TicketRepository;
import pt.ua.workwheels.maintenance.domain.TicketStatus;
import pt.ua.workwheels.maintenance.domain.TicketTransition;
import pt.ua.workwheels.maintenance.domain.TicketValidationException;
import pt.ua.workwheels.maintenance.domain.TicketVersionConflictException;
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
 * so the fault check is repeated after the commit (and again on a repeated resolve). The window
 * that remains is an accepted risk awaiting the Product Owner (spec, W35-D8).
 *
 * <p>After the commit the ticket is resolved for good: a failure while re-checking or reading the
 * vehicle is logged and answered as {@link VehicleRelease#RELEASE_UNCERTAIN}, never as an error
 * that would make the technician believe nothing was saved (review finding M2).
 */
public class TicketWorkService {
    private static final Logger log = LoggerFactory.getLogger(TicketWorkService.class);
    private final TicketRepository tickets;
    private final FleetApi fleet;
    private final LatestTelemetryQuery telemetry;
    private final Duration staleAfter;
    private final Clock clock;
    private final TicketKindEffects effects;

    public TicketWorkService(
            TicketRepository tickets,
            FleetApi fleet,
            LatestTelemetryQuery telemetry,
            Clock clock,
            Duration staleAfter,
            TicketKindEffects effects) {
        this.effects = effects;
        this.tickets = tickets;
        this.fleet = fleet;
        this.telemetry = telemetry;
        this.clock = clock;
        this.staleAfter = staleAfter;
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
                        : current.resolve(subject, now);
        Applied applied;
        try {
            applied =
                    tickets.withVehicleLock(
                            current.vehicleId(),
                            () -> {
                                Ticket saved =
                                        tickets.update(transition.ticket(), transition.change());
                                // WW-33: a refused effect rolls back the status and its history.
                                if (target == TicketStatus.IN_PROGRESS) {
                                    effects.onStart(saved);
                                } else {
                                    effects.onResolve(saved);
                                }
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
        if (release == VehicleRelease.RELEASED) {
            // A fault reported between the check and the commit: put it back, as telemetry would.
            release = recheckFault(current.vehicleId(), release);
        }
        return new StatusChange(
                applied.ticket(),
                TicketEvent.of(applied.ticket(), transition.change()),
                release,
                vehicleOrNull(current.vehicleId()));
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
     *
     * <p>W35-D8 (PO, 2026-12-14): the vehicle row is locked before telemetry is read. Telemetry
     * takes the same row lock when a blocking fault puts the vehicle in maintenance, so the two are
     * serialized: a reading committed first is seen here, and one committed after finds the vehicle
     * available and blocks it in its own transaction. Order: advisory lock, ticket, vehicle row
     * (XD-17).
     *
     * <p>W35-D6 (PO, 2026-12-14): when telemetry reported a fault of the current maintenance, the
     * release also needs a reading that is fresh under BR5 and has no blocking or unknown code.
     */
    private VehicleRelease release(Ticket resolved) {
        if (!resolved.blocking()) {
            return VehicleRelease.NOT_BLOCKING;
        }
        if (tickets.existsUnresolvedBlocking(resolved.vehicleId())) {
            return VehicleRelease.KEPT_BY_TICKET;
        }
        fleet.findByIdForUpdate(resolved.vehicleId());
        Optional<LatestTelemetry> latest = telemetry.findByVehicleId(resolved.vehicleId());
        if (hasBlockingCode(latest)) {
            return VehicleRelease.KEPT_BY_FAULT;
        }
        if (awaitsFreshReading(resolved.vehicleId(), latest)) {
            return VehicleRelease.KEPT_AWAITING_READING;
        }
        MaintenanceChange cause = new MaintenanceChange(resolved.id(), resolved.assigneeSubject());
        return fleet.releaseFromMaintenance(resolved.vehicleId(), cause)
                ? VehicleRelease.RELEASED
                : VehicleRelease.NOT_IN_MAINTENANCE;
    }

    /**
     * W35-D6 (BR18, decided by the PO on PR #106, 2026-12-09): a code of the latest reading whose
     * category blocks, whatever the reading's age; an unlisted code blocks (D-12). Stale or missing
     * telemetry is not proof that a fault is gone, so an old reading of a blocking fault still
     * keeps the vehicle in maintenance.
     */
    private boolean hasActiveBlockingFault(UUID vehicleId) {
        return hasBlockingCode(telemetry.findByVehicleId(vehicleId));
    }

    private static boolean hasBlockingCode(Optional<LatestTelemetry> latest) {
        return latest.map(LatestTelemetry::faultCodes).orElse(List.of()).stream()
                .anyMatch(code -> FaultCategories.forCode(code).blocking());
    }

    /**
     * W35-D6: telemetry took part in the current maintenance, and the latest reading is missing or
     * stale (BR5). A clean latest reading is always newer than the faulty one: the latest state
     * only moves forward in {@code observed_at}, and every telemetry fault came from a reading that
     * was the latest state when it was stored.
     */
    private boolean awaitsFreshReading(UUID vehicleId, Optional<LatestTelemetry> latest) {
        if (!BlockingSpan.telemetryInCurrentMaintenance(tickets.blockingSpans(vehicleId))) {
            return false;
        }
        return latest.isEmpty()
                || ReadingAge.of(latest.get(), clock.instant()).compareTo(staleAfter) > 0;
    }

    private Ticket mine(UUID ticketId, String subject) {
        return tickets.findById(ticketId)
                .filter(t -> t.isAssignedTo(subject))
                .orElseThrow(TicketNotFoundException::new);
    }

    /**
     * A repeat (W35-D2, AC4) writes nothing and does not run the release again. A repeated resolve
     * still says what happened to the vehicle, derived from the current state (review L7), and puts
     * back a vehicle that a blocking fault reported since the release should keep (review M2).
     */
    private StatusChange repeat(Ticket current) {
        VehicleRelease outcome = null;
        if (current.status() == TicketStatus.RESOLVED) {
            outcome = currentOutcome(current);
        }
        return new StatusChange(current, null, outcome, vehicleOrNull(current.vehicleId()));
    }

    private VehicleRelease currentOutcome(Ticket resolved) {
        if (!resolved.blocking()) {
            return VehicleRelease.NOT_BLOCKING;
        }
        try {
            String state =
                    fleet.findById(resolved.vehicleId()).map(VehicleSnapshot::state).orElse(null);
            if ("AVAILABLE".equals(state)) {
                return recheckFault(resolved.vehicleId(), VehicleRelease.RELEASED);
            }
            if (!"MAINTENANCE".equals(state)) {
                return VehicleRelease.NOT_IN_MAINTENANCE;
            }
            if (tickets.existsUnresolvedBlocking(resolved.vehicleId())) {
                return VehicleRelease.KEPT_BY_TICKET;
            }
            Optional<LatestTelemetry> latest = telemetry.findByVehicleId(resolved.vehicleId());
            if (hasBlockingCode(latest)) {
                return VehicleRelease.KEPT_BY_FAULT;
            }
            if (awaitsFreshReading(resolved.vehicleId(), latest)) {
                return VehicleRelease.KEPT_AWAITING_READING;
            }
            // In maintenance with no recorded reason: say so rather than guess.
            return VehicleRelease.RELEASE_UNCERTAIN;
        } catch (RuntimeException e) {
            log.warn("Could not read the outcome of resolved ticket {}", resolved.id(), e);
            return VehicleRelease.RELEASE_UNCERTAIN;
        }
    }

    /**
     * After the commit: a blocking fault now present puts the released vehicle back in maintenance.
     * A trip that started since the release is not interrupted (WW-107 D-04), so the guarded move
     * leaves a vehicle in use alone. A failure here cannot undo the committed resolution, so it is
     * logged and reported as {@link VehicleRelease#RELEASE_UNCERTAIN}.
     */
    private VehicleRelease recheckFault(UUID vehicleId, VehicleRelease released) {
        try {
            if (hasActiveBlockingFault(vehicleId)) {
                fleet.markUnderMaintenanceUnlessInUse(vehicleId, new MaintenanceChange(null, null));
                return VehicleRelease.KEPT_BY_FAULT;
            }
            return released;
        } catch (RuntimeException e) {
            log.warn(
                    "Released vehicle {} could not be re-checked for a blocking fault",
                    vehicleId,
                    e);
            return VehicleRelease.RELEASE_UNCERTAIN;
        }
    }

    private VehicleSnapshot vehicleOrNull(UUID vehicleId) {
        try {
            return fleet.findById(vehicleId).orElse(null);
        } catch (RuntimeException e) {
            log.warn("Vehicle {} could not be read after a ticket change", vehicleId, e);
            return null;
        }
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
