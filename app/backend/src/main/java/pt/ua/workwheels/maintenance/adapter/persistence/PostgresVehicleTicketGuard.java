package pt.ua.workwheels.maintenance.adapter.persistence;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.fleet.api.VehicleTicketGuard;

/** PROTOTYPE: maintenance's implementation of the fleet-owned port. */
@Component
class PostgresVehicleTicketGuard implements VehicleTicketGuard {
    private static final int VEHICLE_LOCK = 0x57574D56;
    private final TicketJpaRepository jpa;

    PostgresVehicleTicketGuard(TicketJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Set<UUID> lockAndFindWithUnresolvedTickets(Collection<UUID> vehicleIds) {
        // Key order, not id order: two vehicles may share a key (UUID.hashCode), see ARCH-06.
        vehicleIds.stream().map(UUID::hashCode).distinct().sorted()
                .forEach(key -> jpa.lockVehicle(VEHICLE_LOCK, key));
        Set<UUID> blocked = new HashSet<>();
        for (UUID id : vehicleIds) {
            if (jpa.existsUnresolved(id)) blocked.add(id);
        }
        return blocked;
    }
}
