package pt.ua.workwheels.fleet.application;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.MaintenanceChange;
import pt.ua.workwheels.fleet.api.VehicleBusyException;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.fleet.api.VehicleSnapshot;
import pt.ua.workwheels.fleet.domain.VehicleVersionConflictException;
import pt.ua.workwheels.organization.api.TenantContext;

/**
 * {@link FleetApi} callers (telemetry on the MQTT thread, later booking jobs) have no authenticated
 * tenant, so each call runs in the explicit system scope (ADR 0016). Deliberately
 * not @Transactional: the scope must be bound before VehicleService opens its transaction, because
 * the tenant scope is applied when a transaction begins.
 */
@Service
class SystemFleetApi implements FleetApi {
    private final VehicleService vehicles;

    SystemFleetApi(VehicleService vehicles) {
        this.vehicles = vehicles;
    }

    @Override
    public Optional<VehicleRef> findByIdentifier(String identifier) {
        return TenantContext.system(() -> vehicles.findByIdentifier(identifier));
    }

    @Override
    public Optional<VehicleSnapshot> findById(UUID vehicleId) {
        return TenantContext.system(() -> vehicles.snapshot(vehicleId));
    }

    /**
     * Joins the caller's transaction when there is one (see {@link FleetApi#findByIdForUpdate}).
     */
    @Override
    public Optional<VehicleSnapshot> findByIdForUpdate(UUID vehicleId) {
        return TenantContext.system(() -> vehicles.snapshotForUpdate(vehicleId));
    }

    @Override
    public VehicleRef registerIfAbsent(
            String identifier,
            String type,
            Map<String, String> attributes,
            UUID organizationId,
            UUID hubId) {
        return TenantContext.system(() ->
                vehicles.registerIfAbsent(identifier, type, attributes, organizationId, hubId));
    }

    /**
     * Idempotent, including under concurrency: the vehicle row is locked and read afresh, so a
     * second caller waits and then finds it already in maintenance. No retry: a caller's
     * transaction (telemetry) is joined, and a failed attempt inside it could not be repeated.
     */
    @Override
    public void markUnderMaintenance(UUID vehicleId) {
        once(() -> {
            vehicles.markUnderMaintenance(vehicleId);
            return null;
        });
    }

    /** The state is checked under the same lock as the move: a trip is never interrupted. */
    @Override
    public void markUnderMaintenanceUnlessInUse(UUID vehicleId, MaintenanceChange cause) {
        once(() -> {
            vehicles.markUnderMaintenanceUnlessInUse(vehicleId, cause);
            return null;
        });
    }

    /**
     * When the caller (maintenance) has a transaction open, this joins it, so the caller's check
     * and this move commit together (WW-35, W35-D8).
     */
    @Override
    public boolean releaseFromMaintenance(UUID vehicleId, MaintenanceChange cause) {
        return once(() -> vehicles.releaseFromMaintenance(vehicleId, cause));
    }

    private static <T> T once(Supplier<T> move) {
        try {
            return TenantContext.system(move::get);
        } catch (VehicleVersionConflictException conflict) {
            throw new VehicleBusyException();
        }
    }
}
