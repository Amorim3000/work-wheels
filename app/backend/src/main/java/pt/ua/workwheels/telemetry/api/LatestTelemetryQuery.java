package pt.ua.workwheels.telemetry.api;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The only way other modules (booking, ...) read telemetry. Empty when the vehicle never reported.
 */
public interface LatestTelemetryQuery {
    Optional<LatestTelemetry> findByVehicleId(UUID vehicleId);

    /**
     * One batch read for availability and booking (A7), replacing the former per-vehicle loop. The
     * implementation joins the vehicle table, so the caller's tenant scope still decides which
     * rows exist.
     */
    Map<UUID, LatestTelemetry> findByVehicleIds(Collection<UUID> vehicleIds);
}
