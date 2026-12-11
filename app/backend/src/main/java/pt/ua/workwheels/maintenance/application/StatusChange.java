package pt.ua.workwheels.maintenance.application;

import pt.ua.workwheels.fleet.api.VehicleSnapshot;
import pt.ua.workwheels.maintenance.domain.Ticket;
import pt.ua.workwheels.maintenance.domain.TicketEvent;

/**
 * The answer to a status change. {@code recorded} is the history row written, null for a repeat
 * (W35-D2). {@code release} is set for a resolve, also when it is a repeat (then derived from the
 * current state); null for a start. {@code vehicle} is the vehicle as it is after the change (null
 * if it could not be read).
 */
public record StatusChange(
        Ticket ticket, TicketEvent recorded, VehicleRelease release, VehicleSnapshot vehicle) {}
