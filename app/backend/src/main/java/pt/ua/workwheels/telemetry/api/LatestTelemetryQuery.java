package pt.ua.workwheels.telemetry.api;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The only way other modules (booking, ...) read telemetry. Empty when the vehicle never reported.
 */
public interface LatestTelemetryQuery {
    Optional<LatestTelemetry> findByVehicleId(UUID vehicleId);

    /** Batch read for availability and booking (A7), avoiding N+1 per-vehicle calls. */
    default Map<UUID, LatestTelemetry> findByVehicleIds(Collection<UUID> vehicleIds) {
        Map<UUID, LatestTelemetry> result = new LinkedHashMap<>();
        for (UUID id : vehicleIds) {
            findByVehicleId(id).ifPresent(t -> result.put(id, t));
        }
        return result;
    }
}
