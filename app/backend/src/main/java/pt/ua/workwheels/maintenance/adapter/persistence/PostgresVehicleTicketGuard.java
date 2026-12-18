package pt.ua.workwheels.maintenance.adapter.persistence;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.fleet.api.VehicleTicketGuard;

/**
 * Maintenance's side of decision E1: the same advisory lock that every ticket write of a vehicle
 * takes, in ascending key order without repeats (XD-17), then the unresolved tickets.
 */
@Repository
class PostgresVehicleTicketGuard implements VehicleTicketGuard {
    private final TicketJpaRepository jpa;

    PostgresVehicleTicketGuard(TicketJpaRepository jpa) {
        this.jpa = jpa;
    }

    /** By lock key; the id only makes the order of two vehicles sharing a key stable. */
    @Override
    public List<UUID> inLockOrder(Collection<UUID> vehicleIds) {
        return vehicleIds.stream()
                .sorted(
                        Comparator.<UUID>comparingInt(PostgresTicketRepository::lockKey)
                                .thenComparing(id -> id))
                .toList();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Set<UUID> findWithUnresolvedTickets(Collection<UUID> vehicleIds) {
        // One read of all of them: unresolved tickets are few, the vehicles asked about many.
        Set<UUID> ticketed = new HashSet<>(jpa.findVehicleIdsWithUnresolved());
        ticketed.retainAll(new HashSet<>(vehicleIds));
        return ticketed;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Set<UUID> lockAndFindWithUnresolvedTickets(Collection<UUID> vehicleIds) {
        vehicleIds.stream()
                .mapToInt(PostgresTicketRepository::lockKey)
                .sorted()
                .distinct()
                .forEach(key -> jpa.lockVehicle(PostgresTicketRepository.VEHICLE_LOCK, key));
        return vehicleIds.stream().filter(jpa::existsUnresolved).collect(Collectors.toSet());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean lockAndHasOpenRelocation(UUID vehicleId) {
        jpa.lockVehicle(
                PostgresTicketRepository.VEHICLE_LOCK, PostgresTicketRepository.lockKey(vehicleId));
        return jpa.existsOpenRelocation(vehicleId);
    }
}
