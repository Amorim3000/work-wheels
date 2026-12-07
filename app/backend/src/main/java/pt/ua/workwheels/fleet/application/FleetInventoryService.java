package pt.ua.workwheels.fleet.application;

import java.util.Arrays;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.fleet.api.FleetInventory;
import pt.ua.workwheels.fleet.api.FleetInventoryQuery;
import pt.ua.workwheels.fleet.api.InventoryVehicle;
import pt.ua.workwheels.fleet.domain.VehicleRepository;
import pt.ua.workwheels.fleet.domain.VehicleState;
import pt.ua.workwheels.fleet.domain.VehicleType;

/**
 * Read-only, in the caller's tenant scope (no {@code TenantContext.system}): row-level security
 * limits the rows exactly as for the vehicle list.
 */
@Service
class FleetInventoryService implements FleetInventoryQuery {
    private final VehicleRepository vehicles;

    FleetInventoryService(VehicleRepository vehicles) {
        this.vehicles = vehicles;
    }

    @Override
    @Transactional(readOnly = true)
    public FleetInventory inventory() {
        return new FleetInventory(
                Arrays.stream(VehicleState.values()).map(Enum::name).toList(),
                Arrays.stream(VehicleType.values()).map(Enum::name).toList(),
                vehicles.findAllStatuses().stream()
                        .map(v ->
                                new InventoryVehicle(
                                        v.id(),
                                        v.type().name(),
                                        v.state().name(),
                                        v.active(),
                                        v.organizationId()))
                        .toList());
    }
}
