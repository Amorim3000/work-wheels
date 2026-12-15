package pt.ua.workwheels.maintenance.application;

import java.time.Duration;
import pt.ua.workwheels.maintenance.domain.Ticket;

/**
 * A row of the technician's list. {@code hubId} is the hub of the vehicle's latest telemetry, null
 * when it never reported (decision W34-D1). {@code locationAge} is the age of that reading (null
 * without a hub) and {@code locationStale} says it is older than the limit, so the hub is only
 * "last seen" there and never the current location (BR5, W34-D7). {@code timeLeft} is negative once
 * overdue.
 */
public record TechnicianTicketView(
        Ticket ticket,
        String vehicleIdentifier,
        String hubId,
        Duration locationAge,
        boolean locationStale,
        Duration timeLeft) {}
