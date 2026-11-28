package pt.ua.workwheels.fleet.api;

import java.util.Optional;
import java.util.UUID;

/**
 * The only way other modules (telemetry, booking, ...) reach the fleet module. Telemetry's {@code
 * vehicle_id} is the business {@code identifier}, never the database id.
 */
public interface FleetApi {
    Optional<VehicleRef> findByIdentifier(String identifier);

    /**
     * Idempotent. Moves AVAILABLE, RESERVED or IN_USE to MAINTENANCE; no-op for MAINTENANCE and
     * RETIRED.
     */
    void markUnderMaintenance(UUID vehicleId);
}
