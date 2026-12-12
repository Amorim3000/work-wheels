package pt.ua.workwheels.fleet.application;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import pt.ua.workwheels.fleet.domain.VehicleType;
import pt.ua.workwheels.organization.api.VehicleTypeCatalogue;

/**
 * Fleet's vehicle-type catalogue offered to organization (WW-23 eligibility) through its port, so
 * the fleet enum stays the only list of types (values still proposed, not confirmed by the PO).
 */
@Component
class FleetVehicleTypes implements VehicleTypeCatalogue {
    private static final Set<String> TYPES =
            Arrays.stream(VehicleType.values())
                    .map(Enum::name)
                    .collect(Collectors.toUnmodifiableSet());

    @Override
    public Set<String> vehicleTypes() {
        return TYPES;
    }
}
