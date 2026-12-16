package pt.ua.workwheels.fleet.application;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.fleet.domain.VehicleRepository;
import pt.ua.workwheels.organization.api.HubOccupancy;

/**
 * Fleet supplies the counts of the capacity rule (F12 option A) in the caller's transaction and
 * scope. Never filtered by state or {@code active} (XD-02, XD-13). Under a client scope only that
 * organization's vehicles are visible, which is complete because only its own vehicles can be at
 * its hubs (I3, enforced by the database).
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
class FleetHubOccupancy implements HubOccupancy {
    private final VehicleRepository vehicles;

    FleetHubOccupancy(VehicleRepository vehicles) {
        this.vehicles = vehicles;
    }

    @Override
    public Map<UUID, Integer> vehiclesAt(Collection<UUID> hubIds) {
        return vehicles.countByHub(hubIds);
    }

    @Override
    public int vehiclesAllocatedTo(UUID organizationId) {
        return Math.toIntExact(vehicles.countByOrganization(organizationId));
    }
}
