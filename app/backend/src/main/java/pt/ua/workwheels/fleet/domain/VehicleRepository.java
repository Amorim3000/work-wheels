package pt.ua.workwheels.fleet.domain;

import java.util.Collection;
import java.util.List;
import java.util.Map;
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
     * Like {@link #findById} but locks the row until the surrounding transaction ends, read afresh
     * even when this transaction had already read it (XD-17), so the caller's update cannot lose an
     * optimistic race (WW-35 release) and what it read holds until commit (WW-116 open, W116-F-26).
     */
    Optional<Vehicle> findByIdForUpdate(UUID id);

    /** Ids of the pool vehicles that look eligible for allocation now; takes no lock. */
    List<UUID> idsEligibleForAllocation();

    Optional<Vehicle> findByIdentifier(String identifier);

    List<Vehicle> findAll();

    List<Vehicle> findByOrganization(UUID organizationId);

    /**
     * Every visible vehicle's countable facts, read with one statement (one snapshot of committed
     * rows), without loading attributes.
     */
    List<VehicleStatus> findAllStatuses();

    /** The organization only, without loading the vehicle (a later locked read must be fresh). */
    Optional<UUID> organizationOf(UUID id);

    /** Vehicles per hub, in any state; hubs without vehicles are absent. */
    Map<UUID, Integer> countByHub(Collection<UUID> hubIds);

    /** Vehicles allocated to the organization, in any state or active flag (XD-02). */
    long countByOrganization(UUID organizationId);
}
