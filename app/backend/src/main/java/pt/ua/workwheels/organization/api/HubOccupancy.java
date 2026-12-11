package pt.ua.workwheels.organization.api;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Port declared by organization and implemented by fleet (dependency inversion, F12 option A): the
 * counts BR11 and BR23 need, without organization importing fleet. Runs in the caller's transaction
 * and tenant scope.
 */
public interface HubOccupancy {
    /**
     * Occupancy (D-05, XD-13): vehicles whose current hub is each given hub, whatever their state
     * or {@code active} flag. Hubs with no vehicle may be absent from the map.
     */
    Map<UUID, Integer> vehiclesAt(Collection<UUID> hubIds);

    /**
     * {@code F} (XD-02): every vehicle allocated to the organization, whatever its state (including
     * RETIRED) or {@code active} flag. The single count for WW-13, WW-23 and WW-105.
     */
    int vehiclesAllocatedTo(UUID organizationId);
}
