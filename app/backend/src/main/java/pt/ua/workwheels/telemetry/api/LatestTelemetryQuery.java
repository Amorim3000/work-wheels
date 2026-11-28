package pt.ua.workwheels.telemetry.api;

import java.util.Optional;
import java.util.UUID;

/**
 * The only way other modules (booking, ...) read telemetry. Empty when the vehicle never reported.
 */
public interface LatestTelemetryQuery {
    Optional<LatestTelemetry> findByVehicleId(UUID vehicleId);
}
