package pt.ua.workwheels.fleet.application;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import pt.ua.workwheels.fleet.api.FleetApi;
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

    @Override
    public VehicleRef registerIfAbsent(
            String identifier, String type, Map<String, String> attributes, UUID organizationId) {
        return TenantContext.system(
                () -> vehicles.registerIfAbsent(identifier, type, attributes, organizationId));
    }

    /**
     * Idempotent, including under concurrency: when another caller changed the same vehicle first
     * (optimistic lock), the vehicle is read again and the rule re-applied, so a second caller
     * finds it already in maintenance and does nothing. Each attempt is its own transaction.
     */
    @Override
    public void markUnderMaintenance(UUID vehicleId) {
        for (int attempt = 1; ; attempt++) {
            try {
                TenantContext.system(() -> {
                    vehicles.markUnderMaintenance(vehicleId);
                    return null;
                });
                return;
            } catch (VehicleVersionConflictException conflict) {
                if (attempt == MAINTENANCE_ATTEMPTS) {
                    throw conflict;
                }
            }
        }
    }
}
