package pt.ua.workwheels.maintenance.application;

import pt.ua.workwheels.maintenance.domain.Ticket;

/**
 * The ticket behind a report and the vehicle identifier to show back (WW-32 AC1). {@code created}
 * is false when the same fault was already reported and still unresolved (AC5, BR6); {@code
 * escalated} when that report made the existing ticket stricter (D8).
 */
public record FaultReportResult(
        Ticket ticket, String vehicleIdentifier, boolean created, boolean escalated) {}
