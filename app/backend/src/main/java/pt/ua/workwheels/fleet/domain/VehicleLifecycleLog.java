package pt.ua.workwheels.fleet.domain;

import java.util.Optional;
import java.util.UUID;

/** Port: the append-only history. Appends join the transaction of the change they record. */
public interface VehicleLifecycleLog {
    /** The organization in a vehicle's first entry (REGISTER or BASELINE); null in the pool. */
    record Origin(UUID organizationId) {}

    void append(LifecycleTransition transition);

    /** Never changes, whatever happens to the vehicle's allocation afterwards. */
    Optional<Origin> originOf(UUID vehicleId);
}
