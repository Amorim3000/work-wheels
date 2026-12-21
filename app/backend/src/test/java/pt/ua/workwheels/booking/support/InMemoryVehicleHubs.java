package pt.ua.workwheels.booking.support;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import pt.ua.workwheels.fleet.api.PlacementResult;
import pt.ua.workwheels.fleet.api.RelocationAssessment;
import pt.ua.workwheels.fleet.api.RelocationOutcome;
import pt.ua.workwheels.fleet.api.RelocationRefusedException;
import pt.ua.workwheels.fleet.api.ReservationOutcome;
import pt.ua.workwheels.fleet.api.ReturnResult;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.fleet.api.VehiclePlacement;

/** Small stateful fleet fake for booking unit tests; it implements the public port contract. */
public final class InMemoryVehicleHubs implements VehicleHubs {
    public record State(
            UUID organizationId,
            UUID hubId,
            UUID relocatingTo,
            String name,
            String status,
            boolean active) {}

    private final Map<UUID, State> vehicles = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> hubs = new ConcurrentHashMap<>();

    public void addHub(UUID id, UUID organizationId) {
        hubs.put(id, organizationId);
    }

    public void add(
            UUID id, UUID organizationId, UUID hubId, String name, String status, boolean active) {
        vehicles.put(id, new State(organizationId, hubId, null, name, status, active));
    }

    public State state(UUID id) {
        return vehicles.get(id);
    }

    @Override
    public ReservationOutcome reserve(UUID vehicleId) {
        State current = vehicles.get(vehicleId);
        if (current == null) return ReservationOutcome.VEHICLE_NOT_FOUND;
        if ("RESERVED".equals(current.status())) return ReservationOutcome.UNCHANGED;
        if (!"AVAILABLE".equals(current.status()) || !current.active() || current.hubId() == null)
            return ReservationOutcome.NOT_APPLICABLE;
        vehicles.put(
                vehicleId,
                new State(
                        current.organizationId(),
                        current.hubId(),
                        null,
                        current.name(),
                        "RESERVED",
                        true));
        return ReservationOutcome.APPLIED;
    }

    @Override
    public ReservationOutcome releaseReservation(UUID vehicleId) {
        State current = vehicles.get(vehicleId);
        if (current == null) return ReservationOutcome.VEHICLE_NOT_FOUND;
        if (!"RESERVED".equals(current.status())) return ReservationOutcome.NOT_APPLICABLE;
        vehicles.put(
                vehicleId,
                new State(
                        current.organizationId(),
                        current.hubId(),
                        null,
                        current.name(),
                        "AVAILABLE",
                        current.active()));
        return ReservationOutcome.APPLIED;
    }

    @Override
    public ReservationOutcome leaveHubForTrip(UUID vehicleId) {
        State current = vehicles.get(vehicleId);
        if (current == null) return ReservationOutcome.VEHICLE_NOT_FOUND;
        if (!"RESERVED".equals(current.status()) || !current.active() || current.hubId() == null)
            return ReservationOutcome.NOT_APPLICABLE;
        vehicles.put(
                vehicleId,
                new State(current.organizationId(), null, null, current.name(), "IN_USE", true));
        return ReservationOutcome.APPLIED;
    }

    @Override
    public ReservationOutcome recoverFromTrip(UUID vehicleId, UUID organizationId) {
        State current = vehicles.get(vehicleId);
        if (current == null) return ReservationOutcome.VEHICLE_NOT_FOUND;
        if (!organizationId.equals(current.organizationId()) || current.hubId() != null)
            return ReservationOutcome.NOT_APPLICABLE;
        if ("MAINTENANCE".equals(current.status())) return ReservationOutcome.UNCHANGED;
        if (!"IN_USE".equals(current.status())) return ReservationOutcome.NOT_APPLICABLE;
        vehicles.put(
                vehicleId,
                new State(
                        current.organizationId(),
                        null,
                        null,
                        current.name(),
                        "MAINTENANCE",
                        current.active()));
        return ReservationOutcome.APPLIED;
    }

    @Override
    public ReturnResult parkAtReturn(
            UUID vehicleId, UUID hubId, BooleanSupplier blockedWhileVehicleLocked) {
        State current = vehicles.get(vehicleId);
        if (current == null) return ReturnResult.of(ReturnResult.Outcome.VEHICLE_NOT_FOUND);
        if (!"IN_USE".equals(current.status()) || current.organizationId() == null)
            return ReturnResult.of(ReturnResult.Outcome.VEHICLE_NOT_PLACEABLE);
        if (!current.organizationId().equals(hubs.get(hubId)))
            return ReturnResult.of(ReturnResult.Outcome.HUB_NOT_FOUND);
        boolean blocked = blockedWhileVehicleLocked.getAsBoolean();
        String status = blocked ? "MAINTENANCE" : "AVAILABLE";
        vehicles.put(
                vehicleId,
                new State(
                        current.organizationId(),
                        hubId,
                        null,
                        current.name(),
                        status,
                        current.active()));
        return new ReturnResult(
                blocked ? ReturnResult.Outcome.PARKED_IN_MAINTENANCE : ReturnResult.Outcome.PARKED,
                status);
    }

    @Override
    public PlacementResult placeFromOperatorLocation(UUID vehicleId, UUID hubId) {
        State current = vehicles.get(vehicleId);
        if (current == null) return PlacementResult.of(PlacementResult.Outcome.VEHICLE_NOT_FOUND);
        if (current.organizationId() == null
                || current.hubId() != null
                || "IN_USE".equals(current.status()))
            return PlacementResult.of(PlacementResult.Outcome.VEHICLE_NOT_PLACEABLE);
        vehicles.put(
                vehicleId,
                new State(
                        current.organizationId(),
                        hubId,
                        null,
                        current.name(),
                        current.status(),
                        current.active()));
        return PlacementResult.of(PlacementResult.Outcome.PLACED);
    }

    @Override
    public RelocationAssessment assessRelocation(
            UUID vehicleId, UUID originHubId, UUID destinationHubId) {
        State current = vehicles.get(vehicleId);
        if (current == null)
            return new RelocationAssessment(null, Optional.of(RelocationOutcome.VEHICLE_NOT_FOUND));
        if (!originHubId.equals(current.hubId()))
            return new RelocationAssessment(
                    current.organizationId(), Optional.of(RelocationOutcome.ORIGIN_MISMATCH));
        if ("IN_USE".equals(current.status()) || "RESERVED".equals(current.status()))
            return new RelocationAssessment(
                    current.organizationId(), Optional.of(RelocationOutcome.VEHICLE_IN_TRIP));
        return new RelocationAssessment(current.organizationId(), Optional.empty());
    }

    @Override
    public void startRelocation(UUID vehicleId, UUID originHubId, UUID destinationHubId) {
        RelocationAssessment assessment =
                assessRelocation(vehicleId, originHubId, destinationHubId);
        if (assessment.refusal().isPresent())
            throw new RelocationRefusedException(assessment.refusal().get());
        State current = vehicles.get(vehicleId);
        vehicles.put(
                vehicleId,
                new State(
                        current.organizationId(),
                        null,
                        destinationHubId,
                        current.name(),
                        current.status(),
                        current.active()));
    }

    @Override
    public void completeRelocation(UUID vehicleId, UUID destinationHubId) {
        State current = vehicles.get(vehicleId);
        if (current == null || !destinationHubId.equals(current.relocatingTo()))
            throw new RelocationRefusedException(RelocationOutcome.VEHICLE_NOT_RELOCATABLE);
        vehicles.put(
                vehicleId,
                new State(
                        current.organizationId(),
                        destinationHubId,
                        null,
                        current.name(),
                        current.status(),
                        current.active()));
    }

    @Override
    public Optional<VehiclePlacement> placement(UUID vehicleId) {
        State current = vehicles.get(vehicleId);
        return current == null
                ? Optional.empty()
                : Optional.of(
                        new VehiclePlacement(
                                vehicleId, current.organizationId(), current.hubId(), null));
    }
}
