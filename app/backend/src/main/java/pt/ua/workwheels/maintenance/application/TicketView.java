package pt.ua.workwheels.maintenance.application;

import java.time.Duration;
import java.util.UUID;
import pt.ua.workwheels.maintenance.domain.Ticket;

/**
 * A ticket as the operator list shows it. {@code timeLeft} is negative once overdue; {@code
 * nearDeadline} applies to unassigned tickets only (US3). {@code tripId} is the overdue trip of a
 * RECOVERY ticket opened by the overdue job (WW-118), null otherwise.
 */
public record TicketView(
        Ticket ticket,
        String vehicleIdentifier,
        Duration timeLeft,
        boolean nearDeadline,
        UUID tripId) {
    public TicketView(
            Ticket ticket, String vehicleIdentifier, Duration timeLeft, boolean nearDeadline) {
        this(ticket, vehicleIdentifier, timeLeft, nearDeadline, null);
    }
}
