package pt.ua.workwheels.fleet.api;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Caller-scoped vehicle reads and ascending {@code FOR NO KEY UPDATE} locks for availability and
 * booking (WW-30 A1/A8). Implementations join the caller's transaction and tenant scope.
 */
public interface HubVehicles {
    List<CandidateVehicle> candidates(UUID hubId, String type);

    List<CandidateVehicle> lockByIds(UUID hubId, String type);

    /** Locks the hub/type candidate set and the supplied vehicle ids together, ascending by id. */
    default List<CandidateVehicle> lockByIds(
            UUID hubId, String type, Collection<UUID> additionalIds) {
        return lockByIds(hubId, type);
    }

    Optional<CandidateVehicle> lockById(UUID vehicleId);

    Optional<CandidateVehicle> candidate(UUID vehicleId);
}
