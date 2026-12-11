package pt.ua.workwheels.fleet.api;

import java.util.Map;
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

    /**
     * Idempotent by identifier (synthetic data loading only): returns the existing vehicle
     * untouched, else registers it allocated to {@code organizationId} (may be null) and, when
     * {@code hubId} is given, places it there under BR11 and activates it. An existing vehicle
     * whose organization, type, attributes, hub or active flag differ fails the load.
     */
    VehicleRef registerIfAbsent(
            String identifier,
            String type,
            Map<String, String> attributes,
            UUID organizationId,
            UUID hubId);
}
