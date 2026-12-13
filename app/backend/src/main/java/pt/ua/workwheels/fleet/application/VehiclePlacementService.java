package pt.ua.workwheels.fleet.application;

import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.fleet.adapter.persistence.VehicleEntity;
import pt.ua.workwheels.fleet.adapter.persistence.VehicleJpaRepository;
import pt.ua.workwheels.fleet.api.PlacementResult;
import pt.ua.workwheels.fleet.api.PlacementResult.Outcome;
import pt.ua.workwheels.fleet.api.RelocationAssessment;
import pt.ua.workwheels.fleet.api.RelocationOutcome;
import pt.ua.workwheels.fleet.api.RelocationRefusedException;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.fleet.api.VehiclePlacement;
import pt.ua.workwheels.fleet.domain.Vehicle;
import pt.ua.workwheels.fleet.domain.VehicleRepository;
import pt.ua.workwheels.fleet.domain.VehicleState;
import pt.ua.workwheels.organization.api.CapacityDecision;
import pt.ua.workwheels.organization.api.HubCapacity;
import pt.ua.workwheels.organization.api.HubView;
import pt.ua.workwheels.organization.api.Hubs;

/**
 * Current-hub operations (contracts/vehicle-current-hub.md). The shared primitives {@link
 * #assignHub} and {@link #clearHub} are package-private; WW-87, WW-88 and WW-33 add their public
 * operations on top of them. Lock order: vehicle row here, then the hub row inside {@link
 * HubCapacity#admitVehicle} (XD-17). The caller's transaction and scope apply.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
class VehiclePlacementService implements VehicleHubs {
    private final VehicleJpaRepository jpa;
    private final VehicleRepository vehicles;
    private final HubCapacity capacity;
    private final Hubs hubs;

    VehiclePlacementService(
            VehicleJpaRepository jpa, VehicleRepository vehicles, HubCapacity capacity, Hubs hubs) {
        this.jpa = jpa;
        this.vehicles = vehicles;
        this.capacity = capacity;
        this.hubs = hubs;
    }

    @Override
    public PlacementResult placeFromOperatorLocation(UUID vehicleId, UUID hubId) {
        Optional<Vehicle> locked = lockVehicle(vehicleId);
        if (locked.isEmpty()) {
            return PlacementResult.of(Outcome.VEHICLE_NOT_FOUND);
        }
        Vehicle vehicle = locked.get();
        if (hubId.equals(vehicle.currentHubId())) {
            return PlacementResult.of(Outcome.PLACED); // repeat: no change, no capacity check
        }
        // 404 before 409 (XD-14): an unknown hub is reported whatever the vehicle's situation.
        Optional<HubView> hub = hubs.find(hubId);
        if (hub.isEmpty()) {
            return PlacementResult.of(Outcome.HUB_NOT_FOUND);
        }
        if (!vehicle.placeableFromOperatorLocation()) {
            return PlacementResult.of(Outcome.VEHICLE_NOT_PLACEABLE);
        }
        return PlacementResult.of(assignHub(vehicle, hub.get()));
    }

    @Override
    public RelocationAssessment assessRelocation(
            UUID vehicleId, UUID originHubId, UUID destinationHubId) {
        Vehicle vehicle = lockedForRelocation(vehicleId);
        HubView origin = existingHub(originHubId);
        HubView destination = existingHub(destinationHubId);
        return new RelocationAssessment(
                vehicle.organizationId(),
                vehicle.relocationRefusal(
                        originHubId, origin.organizationId(), destination.organizationId()));
    }

    @Override
    public void startRelocation(UUID vehicleId, UUID originHubId, UUID destinationHubId) {
        Vehicle vehicle = lockedForRelocation(vehicleId);
        vehicle.relocationRefusal(
                        originHubId,
                        existingHub(originHubId).organizationId(),
                        existingHub(destinationHubId).organizationId())
                .ifPresent(VehiclePlacementService::refuse);
        vehicles.update(vehicle.startingRelocation(destinationHubId));
    }

    @Override
    public void completeRelocation(UUID vehicleId, UUID destinationHubId) {
        Vehicle vehicle = lockedForRelocation(vehicleId);
        HubView destination = existingHub(destinationHubId);
        if (vehicle.state() == VehicleState.IN_USE) {
            refuse(RelocationOutcome.VEHICLE_IN_TRIP);
        }
        if (!destination.organizationId().equals(vehicle.organizationId())) {
            refuse(RelocationOutcome.HUB_NOT_IN_VEHICLE_ORGANIZATION);
        }
        if (!destinationHubId.equals(vehicle.relocatingToHubId())) {
            refuse(RelocationOutcome.VEHICLE_NOT_RELOCATABLE);
        }
        switch (capacity.admitVehicle(destinationHubId, vehicle.organizationId()).outcome()) {
            case ACCEPTED, ACCEPTED_WITH_MARGIN_WARNING ->
                    vehicles.update(vehicle.arrivedAt(destinationHubId));
            case HUB_FULL -> refuse(RelocationOutcome.HUB_FULL);
            default -> refuse(RelocationOutcome.HUB_NOT_FOUND);
        }
    }

    private Vehicle lockedForRelocation(UUID vehicleId) {
        return lockVehicle(vehicleId)
                .orElseThrow(
                        () -> new RelocationRefusedException(RelocationOutcome.VEHICLE_NOT_FOUND));
    }

    private HubView existingHub(UUID hubId) {
        return hubs.find(hubId)
                .orElseThrow(() -> new RelocationRefusedException(RelocationOutcome.HUB_NOT_FOUND));
    }

    private static void refuse(RelocationOutcome outcome) {
        throw new RelocationRefusedException(outcome);
    }

    /**
     * Shared primitive: the vehicle is locked, allocated and at no hub. Checks the hub's
     * organization once for every operation, then BR11 under the hub lock, then writes.
     */
    Outcome assignHub(Vehicle lockedVehicle, HubView hub) {
        if (!hub.organizationId().equals(lockedVehicle.organizationId())) {
            return Outcome.VEHICLE_NOT_PLACEABLE;
        }
        CapacityDecision decision = capacity.admitVehicle(hub.id(), lockedVehicle.organizationId());
        return switch (decision.outcome()) {
            case ACCEPTED, ACCEPTED_WITH_MARGIN_WARNING -> {
                vehicles.update(lockedVehicle.atHub(hub.id()));
                yield Outcome.PLACED;
            }
            case HUB_FULL -> Outcome.HUB_FULL;
            default -> Outcome.HUB_NOT_FOUND;
        };
    }

    /** Seed path (VehicleService.registerIfAbsent): the same primitive, hub looked up first. */
    Outcome placeForSeed(Vehicle lockedVehicle, UUID hubId) {
        return hubs.find(hubId).map(h -> assignHub(lockedVehicle, h)).orElse(Outcome.HUB_NOT_FOUND);
    }

    /** Shared primitive: leaves the current hub. No capacity check (it only frees a place). */
    void clearHub(Vehicle lockedVehicle) {
        if (lockedVehicle.currentHubId() != null) {
            vehicles.update(lockedVehicle.withoutHub());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<VehiclePlacement> placement(UUID vehicleId) {
        return vehicles.findById(vehicleId)
                .map(v ->
                        new VehiclePlacement(
                                v.id(),
                                v.organizationId(),
                                v.currentHubId(),
                                v.currentHubId() == null
                                        ? null
                                        : hubs.find(v.currentHubId())
                                                .map(HubView::name)
                                                .orElse(null)));
    }

    Optional<Vehicle> lockVehicle(UUID vehicleId) {
        Optional<VehicleEntity> row = jpa.findLockedById(vehicleId);
        // Re-read through the repository's mapping; the row is now locked by this transaction.
        return row.flatMap(r -> vehicles.findById(r.getId()));
    }
}
