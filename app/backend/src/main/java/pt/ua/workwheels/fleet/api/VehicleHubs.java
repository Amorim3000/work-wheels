package pt.ua.workwheels.fleet.api;

import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/**
 * A vehicle's current hub (D-05, XD-13), owned by fleet (contracts/vehicle-current-hub.md). WW-105
 * provides initial placement and the read; WW-87, WW-88 and WW-33 add their operations here on top
 * of the same internal primitives. Operations run in the caller's transaction ({@code
 * Propagation.MANDATORY}) and tenant scope, lock the vehicle row first and then the hub row inside
 * {@code organization.api.HubCapacity} (XD-17).
 */
public interface VehicleHubs {
    ReservationOutcome reserve(UUID vehicleId);

    ReservationOutcome releaseReservation(UUID vehicleId);

    ReservationOutcome leaveHubForTrip(UUID vehicleId);

    /**
     * WW-118 FR-010: the vehicle of an overdue trip closed by the operator goes to MAINTENANCE with
     * no hub. In the caller's transaction and tenant scope, under the vehicle lock. Refused ({@code
     * NOT_APPLICABLE}) for a vehicle at a hub, relocating, retired or of another organization;
     * {@code UNCHANGED} when it is already recovered.
     */
    ReservationOutcome recoverFromTrip(UUID vehicleId, UUID organizationId);

    /**
     * Atomically parks a returned in-use vehicle and restores it unless a blocker requires
     * maintenance.
     */
    ReturnResult parkAtReturn(
            UUID vehicleId, UUID hubId, BooleanSupplier blockedWhileVehicleLocked);

    /**
     * Moves an allocated vehicle from the operator's location to a hub of its organization, under
     * BR11. Refused ({@code VEHICLE_NOT_PLACEABLE}) when the vehicle is unallocated, already at
     * another hub, in a trip, or the hub belongs to another organization. Repeating it with the hub
     * the vehicle is already at returns {@code PLACED} and changes nothing. A vehicle in relocation
     * transit is not at the operator's location and is refused (WW-33).
     */
    PlacementResult placeFromOperatorLocation(UUID vehicleId, UUID hubId);

    /**
     * WW-33: locks the vehicle row and says whether it can be relocated from {@code originHubId} to
     * {@code destinationHubId} now. Changes nothing.
     *
     * @throws RelocationRefusedException VEHICLE_NOT_FOUND or HUB_NOT_FOUND
     */
    RelocationAssessment assessRelocation(UUID vehicleId, UUID originHubId, UUID destinationHubId);

    /**
     * WW-33, relocation start: the vehicle leaves the origin hub and is marked as in transit to the
     * destination. Locks the vehicle row; no hub lock, leaving cannot break BR11.
     *
     * @throws RelocationRefusedException nothing changed
     */
    void startRelocation(UUID vehicleId, UUID originHubId, UUID destinationHubId);

    /**
     * WW-33, relocation arrival: the vehicle in transit is placed at the destination, under BR11 at
     * the hub's effective capacity now. Its state is kept. Locks the vehicle row, then the hub.
     *
     * @throws RelocationRefusedException HUB_FULL among others; nothing changed
     */
    void completeRelocation(UUID vehicleId, UUID destinationHubId);

    /** Fleet's location of a vehicle; empty when the vehicle is unknown or outside the scope. */
    Optional<VehiclePlacement> placement(UUID vehicleId);
}
