package pt.ua.workwheels.fleet.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Port implemented by the persistence adapter. */
public interface VehicleRepository {
    /**
     * @throws VehicleIdentifierTakenException when the identifier already exists (enforced by the
     *     database).
     */
    Vehicle insert(Vehicle vehicle);

    /**
     * @throws VehicleVersionConflictException when another transaction changed the vehicle first.
     */
    Vehicle update(Vehicle vehicle);

    Optional<Vehicle> findById(UUID id);

    /**
     * Like {@link #findById} but locks the row until the surrounding transaction ends, so the
     * caller's update cannot lose an optimistic race (WW-35 release) and what it read holds until
     * commit (WW-116 open, W116-F-26).
     */
    Optional<Vehicle> findByIdForUpdate(UUID id);

    Optional<Vehicle> findByIdentifier(String identifier);

    List<Vehicle> findAll();

    List<Vehicle> findByOrganization(UUID organizationId);

    /**
     * Every visible vehicle's countable facts, read with one statement (one snapshot of committed
     * rows), without loading attributes.
     */
    List<VehicleStatus> findAllStatuses();

    /** Read without loading the vehicle, so that a later locked read is fresh. */
    Optional<Allocation> allocationOf(UUID id);

    record Allocation(UUID organizationId, VehicleState state, boolean active) {}
}
