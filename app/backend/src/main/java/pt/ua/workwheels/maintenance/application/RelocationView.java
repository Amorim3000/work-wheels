package pt.ua.workwheels.maintenance.application;

import java.util.UUID;
import pt.ua.workwheels.maintenance.domain.RelocationRoute;
import pt.ua.workwheels.maintenance.domain.Ticket;

/**
 * A relocation as shown to the fleet manager and the assigned technician. The current hub is
 * fleet's, not a telemetry reading.
 */
public record RelocationView(
        Ticket ticket,
        RelocationRoute route,
        String vehicleIdentifier,
        String originHubName,
        String destinationHubName,
        UUID currentHubId,
        String currentHubName) {}
