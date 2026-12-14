package pt.ua.workwheels.maintenance.application;

import java.time.Duration;
import pt.ua.workwheels.maintenance.domain.Ticket;

/**
 * A ticket as the operator list shows it. {@code timeLeft} is negative once overdue; {@code
 * nearDeadline} applies to unassigned tickets only (US3).
 */
public record TicketView(
        Ticket ticket, String vehicleIdentifier, Duration timeLeft, boolean nearDeadline) {}
