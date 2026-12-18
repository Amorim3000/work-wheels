package pt.ua.workwheels.fleet.application;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.fleet.api.PlacementResult;
import pt.ua.workwheels.fleet.api.VehicleRef;
import pt.ua.workwheels.fleet.api.VehicleSnapshot;
import pt.ua.workwheels.fleet.domain.Vehicle;
import pt.ua.workwheels.fleet.domain.VehicleNotFoundException;
import pt.ua.workwheels.fleet.domain.VehicleRepository;
import pt.ua.workwheels.fleet.domain.VehicleState;

@Service
@Transactional
public class VehicleService {
    private final VehicleRepository vehicles;
    private final VehiclePlacementService placement;

    public VehicleService(VehicleRepository vehicles, VehiclePlacementService placement) {
        this.vehicles = vehicles;
        this.placement = placement;
    }

    /**
     * Initial placement over HTTP (WW-105): opens the transaction the placement operation needs,
     * under the caller's scope bound by the web filter.
     */
    public PlacementResult placeFromOperatorLocation(UUID vehicleId, UUID hubId) {
        return placement.placeFromOperatorLocation(vehicleId, hubId);
    }

    public Vehicle register(String identifier, String type, Map<String, String> attributes) {
        return vehicles.insert(Vehicle.register(identifier, type, attributes));
    }

    public Vehicle edit(
            UUID id,
            String identifier,
            String type,
            Map<String, String> attributes,
            Long expectedVersion) {
        Vehicle current = vehicles.findById(id).orElseThrow(VehicleNotFoundException::new);
        return vehicles.update(current.edit(identifier, type, attributes, expectedVersion));
    }

    @Transactional(readOnly = true)
    public List<Vehicle> list(UUID organizationScope) {
        return organizationScope == null
                ? vehicles.findAll()
                : vehicles.findByOrganization(organizationScope);
    }

    /** A vehicle outside the scope is reported as not found so its existence does not leak. */
    @Transactional(readOnly = true)
    public Vehicle get(UUID id, UUID organizationScope) {
        return vehicles.findById(id)
                .filter(v ->
                        organizationScope == null || organizationScope.equals(v.organizationId()))
                .orElseThrow(VehicleNotFoundException::new);
    }

    /** System-facing: reached through SystemFleetApi, which supplies the tenant scope. */
    @Transactional(readOnly = true)
    public Optional<VehicleRef> findByIdentifier(String identifier) {
        return vehicles.findByIdentifier(identifier == null ? "" : identifier.trim())
                .map(v -> new VehicleRef(v.id(), v.identifier()));
    }

    /** System-facing: reached through SystemFleetApi, which supplies the tenant scope. */
    @Transactional(readOnly = true)
    public Optional<VehicleSnapshot> snapshot(UUID vehicleId) {
        return vehicles.findById(vehicleId)
                .map(v ->
                        new VehicleSnapshot(
                                v.id(),
                                v.identifier(),
                                v.state().name(),
                                v.active(),
                                v.organizationId()));
    }

    /**
     * WW-116 (W116-F-26): the snapshot with the vehicle row locked for the rest of the caller's
     * transaction, so the organization and state it shows cannot change before that transaction
     * commits, and a later move of the same row in it cannot lose an optimistic race.
     */
    public Optional<VehicleSnapshot> snapshotForUpdate(UUID vehicleId) {
        return vehicles.findByIdForUpdate(vehicleId)
                .map(v ->
                        new VehicleSnapshot(
                                v.id(),
                                v.identifier(),
                                v.state().name(),
                                v.active(),
                                v.organizationId()));
    }

    /**
     * Synthetic data loading, reached through SystemFleetApi (system tenant scope). A vehicle with
     * a hub is placed through the same BR11 check as any placement and then activated: a seed-only
     * path, not the product activation (WW-91; WW-105 FR-019, D-WW105-21).
     */
    public VehicleRef registerIfAbsent(
            String identifier,
            String type,
            Map<String, String> attributes,
            UUID organizationId,
            UUID hubId) {
        if (hubId != null && organizationId == null) {
            throw new IllegalArgumentException("Only an allocated vehicle can be at a hub");
        }
        String key = identifier == null ? "" : identifier.trim();
        Optional<Vehicle> existing = vehicles.findByIdentifier(key);
        Vehicle v =
                existing.orElseGet(() ->
                        vehicles.insert(
                                Vehicle.register(identifier, type, attributes)
                                        .allocatedTo(organizationId)));
        // Identifiers are globally unique: an existing vehicle of another organization must never
        // be silently adopted.
        if (!Objects.equals(v.organizationId(), organizationId)) {
            throw new IllegalStateException(
                    "Vehicle " + identifier + " already exists in another organization");
        }
        // Same owner is not enough: an existing vehicle edited by a user (type or attributes) is
        // not the seeded inventory, and the loader must not report success over drifted data.
        if (!v.type().name().equals(type) || !v.attributes().equals(attributes)) {
            throw new IllegalStateException(
                    "Vehicle "
                            + identifier
                            + " already exists with a different type or attributes (another seed"
                            + " profile or a user change); load this profile into a fresh or reset"
                            + " database");
        }
        if (existing.isEmpty() && hubId != null) {
            Vehicle locked = placement.lockVehicle(v.id()).orElseThrow();
            PlacementResult.Outcome placed = placement.placeForSeed(locked, hubId);
            if (placed != PlacementResult.Outcome.PLACED) {
                throw new IllegalStateException(
                        "Vehicle "
                                + identifier
                                + " could not be placed at hub "
                                + hubId
                                + ": "
                                + placed);
            }
            v = vehicles.update(vehicles.findById(v.id()).orElseThrow().activatedForSeed());
        }
        // An existing vehicle's current hub and active flag are operational state (trips,
        // relocation,
        // withdrawal), not seed identity: a restart must not fail because a vehicle moved.
        return new VehicleRef(v.id(), v.identifier());
    }

    /**
     * Same rule as {@link #markUnderMaintenance} except that a vehicle in use is left alone. The
     * row is locked for the rest of the caller's transaction even when nothing changes (W35-D8):
     * the release of a resolved ticket locks the same row before it reads telemetry, so a blocking
     * fault stored in this transaction is either seen by that release or blocks the vehicle after
     * it.
     */
    public void markUnderMaintenanceUnlessInUse(UUID vehicleId) {
        Vehicle current =
                vehicles.findByIdForUpdate(vehicleId).orElseThrow(VehicleNotFoundException::new);
        if (current.state() == VehicleState.IN_USE) {
            return;
        }
        Vehicle moved = current.markUnderMaintenance();
        if (moved != current) {
            vehicles.update(moved);
        }
    }

    /**
     * WW-35: MAINTENANCE becomes AVAILABLE (see {@link Vehicle#releaseFromMaintenance}). The row is
     * locked for the rest of the transaction, so the update cannot lose an optimistic race and a
     * caller that joins its own transaction keeps its decision and this move atomic. True when the
     * vehicle was moved.
     */
    public boolean releaseFromMaintenance(UUID vehicleId) {
        Vehicle current =
                vehicles.findByIdForUpdate(vehicleId).orElseThrow(VehicleNotFoundException::new);
        Vehicle released = current.releaseFromMaintenance();
        if (released == current) {
            return false;
        }
        vehicles.update(released);
        return true;
    }

    public void markUnderMaintenance(UUID vehicleId) {
        Vehicle current = vehicles.findById(vehicleId).orElseThrow(VehicleNotFoundException::new);
        Vehicle moved = current.markUnderMaintenance();
        if (moved != current) {
            vehicles.update(moved);
        }
    }
}
