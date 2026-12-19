package pt.ua.workwheels.fleet.application;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pt.ua.workwheels.fleet.api.PlacementResult;
import pt.ua.workwheels.fleet.api.PlacementResult.Outcome;
import pt.ua.workwheels.fleet.api.RelocationAssessment;
import pt.ua.workwheels.fleet.api.RelocationOutcome;
import pt.ua.workwheels.fleet.api.RelocationRefusedException;
import pt.ua.workwheels.fleet.api.ReservationOutcome;
import pt.ua.workwheels.fleet.api.ReturnResult;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.fleet.api.VehiclePlacement;
import pt.ua.workwheels.fleet.api.VehicleWithdrawn;
import pt.ua.workwheels.fleet.domain.LifecycleCause;
import pt.ua.workwheels.fleet.domain.LifecycleTransition;
import pt.ua.workwheels.fleet.domain.Vehicle;
import pt.ua.workwheels.fleet.domain.VehicleLifecycleLog;
import pt.ua.workwheels.fleet.domain.VehicleRepository;
import pt.ua.workwheels.fleet.domain.VehicleState;
import pt.ua.workwheels.organization.api.CapacityDecision;
import pt.ua.workwheels.organization.api.HubCapacity;
import pt.ua.workwheels.organization.api.HubView;
import pt.ua.workwheels.organization.api.Hubs;

/**
 * Current-hub operations (contracts/vehicle-current-hub.md). The shared primitive {@link
 * #assignHub} is package-private; WW-87, WW-88 and WW-33 add their public operations on top of it.
 * Lock order: vehicle row here, then the hub row inside {@link HubCapacity#admitVehicle} (XD-17).
 * The caller's transaction and scope apply.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
class VehiclePlacementService implements VehicleHubs {
    private final VehicleRepository vehicles;
    private final HubCapacity capacity;
    private final Hubs hubs;
    private final VehicleLifecycleLog history;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    VehiclePlacementService(
            VehicleRepository vehicles,
            HubCapacity capacity,
            Hubs hubs,
            VehicleLifecycleLog history,
            ApplicationEventPublisher events,
            Clock clock) {
        this.vehicles = vehicles;
        this.capacity = capacity;
        this.hubs = hubs;
        this.history = history;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public ReturnResult parkAtReturn(
            UUID vehicleId, UUID hubId, BooleanSupplier blockedWhileVehicleLocked) {
        Optional<Vehicle> locked = lockVehicle(vehicleId);
        if (locked.isEmpty()) return ReturnResult.of(ReturnResult.Outcome.VEHICLE_NOT_FOUND);
        Vehicle vehicle = locked.get();
        Optional<HubView> hub = hubs.find(hubId);
        if (hub.isEmpty() || !hub.get().organizationId().equals(vehicle.organizationId())) {
            return ReturnResult.of(ReturnResult.Outcome.HUB_NOT_FOUND);
        }
        if (vehicle.currentHubId() != null
                && vehicle.currentHubId().equals(hubId)
                && (vehicle.state() == VehicleState.AVAILABLE
                        || vehicle.state() == VehicleState.MAINTENANCE)) {
            return parked(vehicle.state());
        }
        if (vehicle.organizationId() == null
                || vehicle.relocatingToHubId() != null
                || (vehicle.currentHubId() != null && !vehicle.currentHubId().equals(hubId))
                || (vehicle.state() != VehicleState.IN_USE
                        && vehicle.state() != VehicleState.MAINTENANCE)) {
            return ReturnResult.of(ReturnResult.Outcome.VEHICLE_NOT_PLACEABLE);
        }
        boolean blocked = blockedWhileVehicleLocked.getAsBoolean();
        CapacityDecision decision = capacity.admitVehicle(hubId, vehicle.organizationId());
        if (decision.outcome() == CapacityDecision.Outcome.HUB_FULL) {
            return ReturnResult.of(ReturnResult.Outcome.HUB_FULL);
        }
        if (decision.outcome() == CapacityDecision.Outcome.HUB_NOT_FOUND) {
            return ReturnResult.of(ReturnResult.Outcome.HUB_NOT_FOUND);
        }
        Vehicle placed = vehicles.update(vehicle.returnedToHub(hubId, blocked));
        if (LifecycleTransition.recorded(vehicle, placed)) {
            history.append(
                    LifecycleTransition.of(
                            vehicle,
                            placed,
                            LifecycleCause.TRIP_ENDED,
                            null,
                            null,
                            clock.instant()));
        }
        if (placed.state() == VehicleState.MAINTENANCE) {
            withdrawnAfterCommit(placed);
        }
        return parked(placed.state());
    }

    @Override
    public ReservationOutcome reserve(UUID vehicleId) {
        Optional<Vehicle> locked = lockVehicle(vehicleId);
        if (locked.isEmpty()) return ReservationOutcome.VEHICLE_NOT_FOUND;
        Vehicle before = locked.get();
        if (before.state() == VehicleState.RESERVED) return ReservationOutcome.UNCHANGED;
        if (!before.active()
                || before.organizationId() == null
                || before.currentHubId() == null
                || before.relocatingToHubId() != null
                || before.state() != VehicleState.AVAILABLE) {
            return ReservationOutcome.NOT_APPLICABLE;
        }
        recordChange(
                before, vehicles.update(before.reserve()), LifecycleCause.BOOKING_WINDOW_OPENED);
        return ReservationOutcome.APPLIED;
    }

    @Override
    public ReservationOutcome releaseReservation(UUID vehicleId) {
        Optional<Vehicle> locked = lockVehicle(vehicleId);
        if (locked.isEmpty()) return ReservationOutcome.VEHICLE_NOT_FOUND;
        Vehicle before = locked.get();
        if (before.state() != VehicleState.RESERVED && before.state() != VehicleState.AVAILABLE)
            return ReservationOutcome.NOT_APPLICABLE;
        recordChange(
                before,
                vehicles.update(before.releaseReservation()),
                LifecycleCause.BOOKING_RELEASED);
        return ReservationOutcome.APPLIED;
    }

    @Override
    public ReservationOutcome leaveHubForTrip(UUID vehicleId) {
        Optional<Vehicle> locked = lockVehicle(vehicleId);
        if (locked.isEmpty()) return ReservationOutcome.VEHICLE_NOT_FOUND;
        Vehicle before = locked.get();
        // A refusal is a value, never an exception (contracts/fleet-vehicle-effects.md): a reserved
        // vehicle may have been deactivated while the start waited for its deposit.
        if (before.state() != VehicleState.RESERVED
                || !before.active()
                || before.organizationId() == null
                || before.currentHubId() == null
                || before.relocatingToHubId() != null) return ReservationOutcome.NOT_APPLICABLE;
        recordChange(
                before, vehicles.update(before.leaveHubForTrip()), LifecycleCause.TRIP_STARTED);
        return ReservationOutcome.APPLIED;
    }

    @Override
    public ReservationOutcome recoverFromTrip(UUID vehicleId, UUID organizationId) {
        Optional<Vehicle> locked = lockVehicle(vehicleId);
        if (locked.isEmpty()) return ReservationOutcome.VEHICLE_NOT_FOUND;
        Vehicle before = locked.get();
        if (!organizationId.equals(before.organizationId())
                || (before.state() != VehicleState.IN_USE
                        && before.state() != VehicleState.MAINTENANCE)
                || before.currentHubId() != null
                || before.relocatingToHubId() != null) return ReservationOutcome.NOT_APPLICABLE;
        Vehicle after = before.recoveredFromTrip();
        if (after == before) return ReservationOutcome.UNCHANGED;
        recordChange(before, vehicles.update(after), LifecycleCause.TRIP_ENDED);
        return ReservationOutcome.APPLIED;
    }

    private void recordChange(Vehicle before, Vehicle after, LifecycleCause cause) {
        if (LifecycleTransition.recorded(before, after)) {
            history.append(
                    LifecycleTransition.of(before, after, cause, null, null, clock.instant()));
        }
    }

    private static ReturnResult parked(VehicleState state) {
        return new ReturnResult(
                state == VehicleState.MAINTENANCE
                        ? ReturnResult.Outcome.PARKED_IN_MAINTENANCE
                        : ReturnResult.Outcome.PARKED,
                state.name());
    }

    private void withdrawnAfterCommit(Vehicle vehicle) {
        VehicleWithdrawn event =
                new VehicleWithdrawn(
                        vehicle.id(),
                        vehicle.organizationId(),
                        VehicleWithdrawn.Reason.BLOCKED,
                        clock.instant(),
                        vehicle.version());
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        events.publishEvent(event);
                    }
                });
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
        return vehicles.findByIdForUpdate(vehicleId);
    }
}
