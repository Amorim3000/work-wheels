package pt.ua.workwheels.telemetry.support;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.VehicleRef;

/**
 * Deterministic stand-in for the fleet module. FleetApi has no way to leave MAINTENANCE, which is
 * the contract under test.
 */
public class FakeFleet implements FleetApi {
    private final Map<String, VehicleRef> byIdentifier = new ConcurrentHashMap<>();
    private final List<UUID> maintenanceCalls = new CopyOnWriteArrayList<>();

    public VehicleRef register(String identifier) {
        VehicleRef ref = new VehicleRef(UUID.randomUUID(), identifier);
        byIdentifier.put(identifier, ref);
        return ref;
    }

    public List<UUID> maintenanceCalls() {
        return maintenanceCalls;
    }

    public boolean underMaintenance(UUID vehicleId) {
        return maintenanceCalls.contains(vehicleId);
    }

    @Override
    public Optional<VehicleRef> findByIdentifier(String identifier) {
        return Optional.ofNullable(byIdentifier.get(identifier));
    }

    @Override
    public void markUnderMaintenance(UUID vehicleId) {
        maintenanceCalls.add(vehicleId);
    }

    @Override
    public VehicleRef registerIfAbsent(
            String identifier,
            String type,
            Map<String, String> attributes,
            UUID organizationId,
            UUID hubId) {
        return byIdentifier.computeIfAbsent(identifier, i -> new VehicleRef(UUID.randomUUID(), i));
    }
}
