package pt.ua.workwheels.fleet.api;

import java.util.Optional;
import java.util.UUID;

/**
 * A vehicle's current hub (D-05, XD-13), owned by fleet (contracts/vehicle-current-hub.md). WW-105
 * provides initial placement and the read; WW-87, WW-88 and WW-33 add their operations here on top
 * of the same internal primitives. Operations run in the caller's transaction ({@code
 * Propagation.MANDATORY}) and tenant scope, lock the vehicle row first and then the hub row inside
 * {@code organization.api.HubCapacity} (XD-17).
 */
public interface VehicleHubs {
    /**
     * Moves an allocated vehicle from the operator's location to a hub of its organization, under
     * BR11. Refused ({@code VEHICLE_NOT_PLACEABLE}) when the vehicle is unallocated, already at
     * another hub, in a trip, or the hub belongs to another organization. Repeating it with the hub
     * the vehicle is already at returns {@code PLACED} and changes nothing.
     */
    PlacementResult placeFromOperatorLocation(UUID vehicleId, UUID hubId);

    /** Fleet's location of a vehicle; empty when the vehicle is unknown or outside the scope. */
    Optional<VehiclePlacement> placement(UUID vehicleId);
}
