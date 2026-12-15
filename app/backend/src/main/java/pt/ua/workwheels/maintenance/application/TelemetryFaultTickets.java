package pt.ua.workwheels.maintenance.application;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pt.ua.workwheels.maintenance.domain.BlockingSpan;
import pt.ua.workwheels.maintenance.domain.TicketVehicleNotFoundException;
import pt.ua.workwheels.maintenance.domain.VehicleRetiredException;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.telemetry.api.PendingFault;
import pt.ua.workwheels.telemetry.api.PendingFaults;

/**
 * WW-28, decision E2: opens the maintenance tickets of the faults that telemetry recorded. Each
 * fault goes through {@link TicketService#open}, so it gets the same rules as an operator's ticket:
 * one unresolved ticket per vehicle and category (BR6, a repeat returns the existing ticket and may
 * raise it, D8), the SLA deadline (BR16), and the vehicle lock and block in one transaction (E6).
 *
 * <p>A fault is confirmed only after its ticket exists, so a crash or a failed attempt leaves it
 * waiting for the next run. A vehicle that no longer exists or is retired can never get a ticket:
 * that fault is dropped and logged.
 */
public class TelemetryFaultTickets {
    /** The creator recorded on these tickets: not a person, so no membership is checked. */
    public static final String CREATED_BY = BlockingSpan.TELEMETRY_ACTOR;

    private static final Logger log = LoggerFactory.getLogger(TelemetryFaultTickets.class);

    private final PendingFaults pending;
    private final TicketService tickets;
    private final int batchSize;

    public TelemetryFaultTickets(PendingFaults pending, TicketService tickets, int batchSize) {
        this.pending = pending;
        this.tickets = tickets;
        this.batchSize = batchSize;
    }

    /** Handles one batch of waiting faults and returns how many it took. */
    public int processPending() {
        List<PendingFault> batch = pending.oldest(batchSize);
        for (PendingFault fault : batch) {
            handle(fault);
        }
        return batch.size();
    }

    private void handle(PendingFault fault) {
        try {
            // No caller exists: the work states its scope before the transaction begins (ADR 0016).
            OpenResult result = TenantContext.system(() -> tickets.open(command(fault)));
            pending.done(fault);
            log.info(
                    "Telemetry fault {} ({}) of vehicle {}: ticket {} {}",
                    fault.faultCode(),
                    fault.faultCategory(),
                    fault.vehicleId(),
                    result.ticket().id(),
                    result.created() ? "opened" : result.escalated() ? "raised" : "already open");
        } catch (TicketVehicleNotFoundException | VehicleRetiredException e) {
            log.warn(
                    "Telemetry fault {} of vehicle {} dropped: no ticket can be opened ({})",
                    fault.faultCode(),
                    fault.vehicleId(),
                    e.getClass().getSimpleName());
            pending.done(fault);
        } catch (RuntimeException e) {
            log.warn(
                    "Telemetry fault {} of vehicle {} kept for another attempt (attempt {})",
                    fault.faultCode(),
                    fault.vehicleId(),
                    fault.attempts() + 1,
                    e);
            pending.failed(fault, e.toString());
        }
    }

    static OpenTicketCommand command(PendingFault fault) {
        return new OpenTicketCommand(
                fault.vehicleId(),
                "REPAIR",
                priority(fault.faultCategory()),
                fault.blocking(),
                fault.faultCategory(),
                description(fault),
                CREATED_BY);
    }

    /**
     * Priority of a telemetry ticket by category (WW-28, proposal of the owner on 2026-12-11,
     * pending the Product Owner): brakes, safety and unknown faults are P1 (4 h); battery and motor
     * P2 (24 h); cosmetic P3 (72 h). A category this table does not know is treated as P1.
     */
    static String priority(String category) {
        return switch (category) {
            case "BATTERY", "MOTOR" -> "P2";
            case "COSMETIC_BODY", "COSMETIC_SADDLE" -> "P3";
            default -> "P1";
        };
    }

    /**
     * The fault and where the vehicle was (US08 AC2: "a ticket records the fault and location").
     */
    static String description(PendingFault fault) {
        return "Reported by telemetry: fault code "
                + fault.faultCode()
                + " ("
                + fault.faultCategory()
                + ") at hub "
                + fault.hubId()
                + ", reading of "
                + fault.observedAt()
                + ".";
    }
}
