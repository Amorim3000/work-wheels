package pt.ua.workwheels.maintenance.support;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.fleet.api.VehicleBusyException;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.fleet.api.VehicleSnapshot;

/** Deterministic stand-in for the fleet module: records the maintenance calls it receives. */
public class FakeVehicles implements FleetApi {
    private final Map<UUID, VehicleSnapshot> byId = new ConcurrentHashMap<>();
    private final Map<UUID, String> stale = new ConcurrentHashMap<>();
    private final List<UUID> maintenanceCalls = new CopyOnWriteArrayList<>();
    private final List<UUID> unlessInUseCalls = new CopyOnWriteArrayList<>();
    private final java.util.concurrent.atomic.AtomicInteger busy =
            new java.util.concurrent.atomic.AtomicInteger();
    private final List<UUID> lockedReads = new CopyOnWriteArrayList<>();
    private final java.util.concurrent.atomic.AtomicInteger lockedReadsInside =
            new java.util.concurrent.atomic.AtomicInteger();
    private final BooleanSupplier inTransaction;

    public FakeVehicles() {
        this(() -> false);
    }

    /** {@code inTransaction}: whether the caller is inside the ticket transaction right now. */
    public FakeVehicles(BooleanSupplier inTransaction) {
        this.inTransaction = inTransaction;
    }

    /** The vehicles read through {@link #findByIdForUpdate}, in order. */
    public List<UUID> lockedReads() {
        return lockedReads;
    }

    /** How many of those reads happened inside the ticket transaction. */
    public int lockedReadsInsideTransaction() {
        return lockedReadsInside.get();
    }

    @Override
    public Optional<VehicleSnapshot> findByIdForUpdate(UUID vehicleId) {
        lockedReads.add(vehicleId);
        if (inTransaction.getAsBoolean()) {
            lockedReadsInside.incrementAndGet();
        }
        return findById(vehicleId);
    }

    public UUID add(String state, UUID organizationId) {
        UUID id = UUID.randomUUID();
        byId.put(id, new VehicleSnapshot(id, "FAKE-" + id, state, true, organizationId));
        return id;
    }

    public List<UUID> maintenanceCalls() {
        return maintenanceCalls;
    }

    /** The vehicles for which the guarded operation (never moves a vehicle in use) was asked. */
    public List<UUID> unlessInUseCalls() {
        return unlessInUseCalls;
    }

    /** The next {@code n} guarded moves fail like a fleet whose retries ran out. */
    public void failNextGuardedMoves(int n) {
        busy.set(n);
    }

    @Override
    public void markUnderMaintenanceUnlessInUse(UUID vehicleId) {
        unlessInUseCalls.add(vehicleId);
        if (busy.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            throw new VehicleBusyException();
        }
        FleetApi.super.markUnderMaintenanceUnlessInUse(vehicleId);
    }

    /**
     * The next read of this vehicle returns a snapshot with {@code staleState} (as if the state
     * changed right after it was read); later reads return the real state.
     */
    public void staleOnce(UUID vehicleId, String staleState) {
        stale.put(vehicleId, staleState);
    }

    @Override
    public Optional<VehicleSnapshot> findById(UUID vehicleId) {
        VehicleSnapshot real = byId.get(vehicleId);
        String staleState = stale.remove(vehicleId);
        if (real != null && staleState != null) {
            return Optional.of(
                    new VehicleSnapshot(
                            real.id(),
                            real.identifier(),
                            staleState,
                            real.active(),
                            real.organizationId()));
        }
        return Optional.ofNullable(real);
    }

    @Override
    public Optional<VehicleRef> findByIdentifier(String identifier) {
        return byId.values().stream()
                .filter(v -> v.identifier().equals(identifier))
                .findFirst()
                .map(v -> new VehicleRef(v.id(), v.identifier()));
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
        throw new UnsupportedOperationException("not needed by the maintenance tests");
    }
}
