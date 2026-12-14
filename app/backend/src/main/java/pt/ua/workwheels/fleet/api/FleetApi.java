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
     * Like {@link #findById}, but the vehicle row stays locked until the caller's transaction ends,
     * and this joins that transaction: what the snapshot says about the organization and the state
     * holds until the caller commits (WW-116, W116-F-26). Outside a transaction it is just a read.
     * The default only serves test doubles; {@code SystemFleetApi} takes the lock.
     */
    default Optional<VehicleSnapshot> findByIdForUpdate(UUID vehicleId) {
        return findById(vehicleId);
    }

    /**
     * Idempotent. Moves AVAILABLE, RESERVED or IN_USE to MAINTENANCE; no-op for MAINTENANCE and
     * RETIRED, so a late fault of a retired vehicle changes nothing and is not an error.
     */
    void markUnderMaintenance(UUID vehicleId);

    /**
     * Like {@link #markUnderMaintenance} but never moves a vehicle that is IN_USE, so a trip is not
     * interrupted (WW-107 D-04). The check and the move are one decision, not a read followed by a
     * write; the default only serves test doubles, {@code SystemFleetApi} does it atomically.
     * Idempotent; unknown ids fail like {@link #markUnderMaintenance}.
     */
    default void markUnderMaintenanceUnlessInUse(UUID vehicleId, MaintenanceChange cause) {
        findById(vehicleId)
                .filter(v -> !"IN_USE".equals(v.state()))
                .ifPresent(v -> markUnderMaintenance(vehicleId));
    }

    /** Backwards-compatible overload for callers not yet passing {@link MaintenanceChange}. */
    default void markUnderMaintenanceUnlessInUse(UUID vehicleId) {
        markUnderMaintenanceUnlessInUse(vehicleId, new MaintenanceChange(null, null));
    }

    /**
     * WW-35 (BR18): moves a vehicle in MAINTENANCE to AVAILABLE and leaves every other state alone
     * (a retired vehicle stays retired, a vehicle in use is not touched). The active flag is never
     * changed: an inactive vehicle becomes available but stays inactive (ADR 0013). The caller
     * decides that nothing blocks the vehicle any more; this operation only makes the move, with
     * the vehicle row locked, and joins the caller's transaction when there is one. Returns true
     * when the vehicle was moved. Unknown ids fail like {@link #markUnderMaintenance}.
     */
    boolean releaseFromMaintenance(UUID vehicleId, MaintenanceChange cause);

    /** Backwards-compatible overload for callers not yet passing {@link MaintenanceChange}. */
    default boolean releaseFromMaintenance(UUID vehicleId) {
        return releaseFromMaintenance(vehicleId, new MaintenanceChange(null, null));
    }

    /**
     * Idempotent by identifier (synthetic data loading only): returns the existing vehicle
     * untouched, else registers it allocated to {@code organizationId} (may be null) and, when
     * {@code hubId} is given, places it there under BR11 and activates it. An existing vehicle
     * registered into another organization, or with another type or attributes, fails the load; its
     * current allocation, hub, state and active flag are operational and are left as they are.
     */
    VehicleRef registerIfAbsent(
            String identifier,
            String type,
            Map<String, String> attributes,
            UUID organizationId,
            UUID hubId);

    /** Backwards-compatible overload without hub placement. */
    default VehicleRef registerIfAbsent(
            String identifier, String type, Map<String, String> attributes, UUID organizationId) {
        return registerIfAbsent(identifier, type, attributes, organizationId, null);
    }
}
