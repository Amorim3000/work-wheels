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
     * Like {@link #markUnderMaintenance} but never moves a vehicle that is IN_USE, so a trip is not
     * interrupted (WW-107 D-04). The check and the move are one decision, not a read followed by a
     * write; the default only serves test doubles, {@code SystemFleetApi} does it atomically.
     * Idempotent; unknown ids fail like {@link #markUnderMaintenance}.
     */
    default void markUnderMaintenanceUnlessInUse(UUID vehicleId) {
        findById(vehicleId)
                .filter(v -> !"IN_USE".equals(v.state()))
                .ifPresent(v -> markUnderMaintenance(vehicleId));
    }

    /**
     * Idempotent by identifier (synthetic data loading): returns the existing vehicle untouched,
     * else registers it allocated to {@code organizationId} (may be null).
     */
    VehicleRef registerIfAbsent(
            String identifier, String type, Map<String, String> attributes, UUID organizationId);
}
