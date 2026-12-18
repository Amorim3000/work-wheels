package pt.ua.workwheels.fleet.api;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Caller-scoped vehicle reads and ascending {@code FOR NO KEY UPDATE} locks for availability and
 * booking (WW-30 A1/A8). Lock methods join the caller's transaction and tenant scope; they never
 * switch to fleet's system scope.
 */
public interface HubVehicles {
    /** Read-only fresh facts for vehicles of this type in the hub's organization. */
    List<CandidateVehicle> candidates(UUID hubId, String type);

    /** Locks all vehicles of this type in the hub's organization, in id order, in one query. */
    List<CandidateVehicle> lockByIds(UUID hubId, String type);

    /** Locks the hub/type candidate set and the supplied vehicle ids together, ascending by id. */
    List<CandidateVehicle> lockByIds(UUID hubId, String type, Collection<UUID> additionalIds);

    /** Read-only fresh facts for one visible vehicle. */
    Optional<CandidateVehicle> candidate(UUID vehicleId);

    /** Locks one visible vehicle and returns its fresh facts in the caller's transaction. */
    Optional<CandidateVehicle> lockById(UUID vehicleId);
}
