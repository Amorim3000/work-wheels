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

    /** A read-only snapshot by database id, for modules that hold a vehicle id (maintenance). */
    Optional<VehicleSnapshot> findById(UUID vehicleId);

    /**
     * Idempotent. Moves AVAILABLE, RESERVED or IN_USE to MAINTENANCE; no-op for MAINTENANCE and
     * RETIRED.
     */
    void markUnderMaintenance(UUID vehicleId);

    /**
     * Idempotent by identifier (synthetic data loading): returns the existing vehicle untouched,
     * else registers it allocated to {@code organizationId} (may be null).
     */
    VehicleRef registerIfAbsent(
            String identifier, String type, Map<String, String> attributes, UUID organizationId);
}
