package pt.ua.workwheels.fleet.api;

import java.util.UUID;

/**
 * Where a vehicle is (FR-021): its allocation and its current hub, which is Fleet's official
 * location. Telemetry {@code hub_id} is only the last reported location.
 *
 * @param currentHubId null in a trip, in relocation transit or at the operator's location (D-05)
 * @param currentHubName the hub's name when the caller's scope can see it, else null
 */
public record VehiclePlacement(
        UUID vehicleId, UUID organizationId, UUID currentHubId, String currentHubName) {}
