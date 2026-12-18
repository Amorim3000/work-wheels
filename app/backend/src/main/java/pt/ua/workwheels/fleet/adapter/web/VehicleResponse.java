package pt.ua.workwheels.fleet.adapter.web;

import java.util.Map;
import java.util.UUID;
import pt.ua.workwheels.fleet.domain.Vehicle;

record VehicleResponse(
        UUID id,
        String identifier,
        String type,
        String state,
        boolean active,
        Map<String, String> attributes,
        UUID organizationId,
        UUID currentHubId,
        UUID relocatingToHubId,
        Long version) {
    static VehicleResponse of(Vehicle v) {
        return new VehicleResponse(
                v.id(),
                v.identifier(),
                v.type().name(),
                v.state().name(),
                v.active(),
                v.attributes(),
                v.organizationId(),
                v.currentHubId(),
                v.relocatingToHubId(),
                v.version());
    }
}
