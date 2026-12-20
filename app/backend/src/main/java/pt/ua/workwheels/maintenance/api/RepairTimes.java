package pt.ua.workwheels.maintenance.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Read-only fault repair times for WW-90 (mean time to repair), in the caller's tenant scope
 * (row-level security on {@code maintenance_ticket} and {@code ticket_event}). Never switches to
 * the system scope.
 */
public interface RepairTimes {
    /**
     * {@code REPAIR} tickets (not {@code RELOCATION} or {@code RECOVERY}: ADR 0013 "only real
     * faults") whose {@code RESOLVED} event is in {@code [from, to)}, with their opening time
     * (WW-90 Q-05: resolution inside the period decides).
     */
    List<Repair> resolvedBetween(Instant from, Instant to);

    record Repair(UUID ticketId, Instant openedAt, Instant resolvedAt) {}
}
