package pt.ua.workwheels.fleet.domain;

import java.util.UUID;

/** The countable facts of a vehicle, without its attributes (read model for dashboards). */
public record VehicleStatus(
        UUID id, VehicleType type, VehicleState state, boolean active, UUID organizationId) {}
