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

    /**
     * One batch read for availability and booking (A7). The production implementation does one SQL
     * query and joins the vehicle table, so the caller's tenant scope still decides which rows
     * exist. The default only serves test doubles written as a one-method lambda.
     */
    default Map<UUID, LatestTelemetry> findByVehicleIds(Collection<UUID> vehicleIds) {
        Map<UUID, LatestTelemetry> result = new LinkedHashMap<>();
        for (UUID id : vehicleIds) {
            findByVehicleId(id).ifPresent(t -> result.put(id, t));
        }
        return result;
    }
}
