package pt.ua.workwheels.maintenance.application;

import java.time.Duration;
import pt.ua.workwheels.maintenance.domain.Ticket;

/**
 * A row of the technician's list. {@code hubId} is the hub of the vehicle's latest telemetry, null
 * when it never reported (decision W34-D1); {@code timeLeft} is negative once overdue.
 */
public record TechnicianTicketView(
        Ticket ticket, String vehicleIdentifier, String hubId, Duration timeLeft) {}
