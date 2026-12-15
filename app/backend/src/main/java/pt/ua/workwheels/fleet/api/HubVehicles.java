package pt.ua.workwheels.fleet.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Caller-scoped vehicle facts for booking and availability. Lock methods join the caller's
 * transaction and tenant scope; they never switch to fleet's system scope.
 */
public interface HubVehicles {
    /** Read-only fresh facts for vehicles of this type in the hub's organization. */
    List<CandidateVehicle> candidates(UUID hubId, String type);

    /** Locks all vehicles of this type in the hub's organization, in id order, in one query. */
    List<CandidateVehicle> lockByIds(UUID hubId, String type);

    /** Read-only fresh facts for one visible vehicle. */
    Optional<CandidateVehicle> candidate(UUID vehicleId);

    /** Locks one visible vehicle and returns its fresh facts in the caller's transaction. */
    Optional<CandidateVehicle> lockById(UUID vehicleId);
}
