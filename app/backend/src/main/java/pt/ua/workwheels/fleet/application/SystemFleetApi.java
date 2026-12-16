package pt.ua.workwheels.fleet.application;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.VehicleRef;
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
    public VehicleRef registerIfAbsent(
            String identifier,
            String type,
            Map<String, String> attributes,
            UUID organizationId,
            UUID hubId) {
        return TenantContext.system(() ->
                vehicles.registerIfAbsent(identifier, type, attributes, organizationId, hubId));
    }

    @Override
    public void markUnderMaintenance(UUID vehicleId) {
        TenantContext.system(() -> {
            vehicles.markUnderMaintenance(vehicleId);
            return null;
        });
    }
}
