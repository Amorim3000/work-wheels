package pt.ua.workwheels.fleet.application;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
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
    private static final int MAINTENANCE_ATTEMPTS = 5;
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
     * Idempotent, including under concurrency: when another caller changed the same vehicle first
     * (optimistic lock), the vehicle is read again and the rule re-applied, so a second caller
     * finds it already in maintenance and does nothing. Each attempt is its own transaction.
     */
    @Override
    public void markUnderMaintenance(UUID vehicleId) {
        retrying(() -> vehicles.markUnderMaintenance(vehicleId));
    }

    /**
     * The state is checked inside the same attempt as the update, and a conflict re-reads it, so a
     * vehicle that starts a trip meanwhile is seen as IN_USE and left alone.
     */
    @Override
    public void markUnderMaintenanceUnlessInUse(UUID vehicleId, MaintenanceChange cause) {
        retrying(() -> vehicles.markUnderMaintenanceUnlessInUse(vehicleId, cause));
    }

    /**
     * One attempt, no retry loop: the vehicle row is locked for the move, so it cannot lose an
     * optimistic race. When the caller (maintenance) has a transaction open, this joins it, so the
     * caller's check and this move commit together (WW-35, W35-D8).
     */
    @Override
    public boolean releaseFromMaintenance(UUID vehicleId, MaintenanceChange cause) {
        try {
            return TenantContext.system(() -> vehicles.releaseFromMaintenance(vehicleId, cause));
        } catch (VehicleVersionConflictException conflict) {
            throw new VehicleBusyException();
        }
    }

    private static void retrying(Runnable attempt) {
        for (int n = 1; ; n++) {
            try {
                TenantContext.system(() -> {
                    attempt.run();
                    return null;
                });
                return;
            } catch (VehicleVersionConflictException conflict) {
                if (n == MAINTENANCE_ATTEMPTS) {
                    throw new VehicleBusyException();
                }
            }
        }
    }
}
