package pt.ua.workwheels.fleet.adapter.persistence;

import jakarta.persistence.EntityManager;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Repository;
import pt.ua.workwheels.fleet.domain.Vehicle;
import pt.ua.workwheels.fleet.domain.VehicleIdentifierTakenException;
import pt.ua.workwheels.fleet.domain.VehicleNotFoundException;
import pt.ua.workwheels.fleet.domain.VehicleRepository;
import pt.ua.workwheels.fleet.domain.VehicleState;
import pt.ua.workwheels.fleet.domain.VehicleStatus;
import pt.ua.workwheels.fleet.domain.VehicleType;
import pt.ua.workwheels.fleet.domain.VehicleVersionConflictException;

@Repository
class PostgresVehicleRepository implements VehicleRepository {
    private static final String IDENTIFIER_CONSTRAINT = "uq_vehicle_identifier_ci";
    private final VehicleJpaRepository jpa;
    private final EntityManager entityManager;

    PostgresVehicleRepository(VehicleJpaRepository jpa, EntityManager entityManager) {
        this.jpa = jpa;
        this.entityManager = entityManager;
    }

    @Override
    public Vehicle insert(Vehicle vehicle) {
        VehicleEntity entity = new VehicleEntity();
        entity.setId(vehicle.id());
        entity.setIdentifier(vehicle.identifier());
        copyMutable(vehicle, entity);
        try {
            // The UNIQUE constraint is the only authority on uniqueness: no check-then-insert race.
            return toDomain(jpa.saveAndFlush(entity));
        } catch (DataIntegrityViolationException e) {
            if (e.getCause() instanceof ConstraintViolationException violation
                    && IDENTIFIER_CONSTRAINT.equals(violation.getConstraintName())) {
                throw new VehicleIdentifierTakenException();
            }
            throw e;
        }
    }

    @Override
    public Vehicle update(Vehicle vehicle) {
        VehicleEntity entity =
                jpa.findById(vehicle.id()).orElseThrow(VehicleNotFoundException::new);
        copyMutable(vehicle, entity);
        try {
            return toDomain(jpa.saveAndFlush(entity));
        } catch (OptimisticLockingFailureException e) {
            throw new VehicleVersionConflictException();
        }
    }

    @Override
    public Optional<Vehicle> findById(UUID id) {
        return jpa.findById(id).map(PostgresVehicleRepository::toDomain);
    }

    @Override
    public Optional<Vehicle> findByIdForUpdate(UUID id) {
        // The caller's transaction may have read this vehicle already (telemetry finds it by
        // identifier first). Lock the row without touching that entity, then read it: a locking
        // read of a versioned entity would insist on the version it cached, and fail if another
        // writer committed while it waited.
        entityManager
                .createNativeQuery("SELECT id FROM vehicle WHERE id = ?1 FOR NO KEY UPDATE")
                .setParameter(1, id)
                .getResultList();
        return jpa.findById(id)
                .map(entity -> {
                    entityManager.refresh(entity);
                    return toDomain(entity);
                });
    }

    @Override
    public List<UUID> idsEligibleForAllocation() {
        return jpa.findUnallocatedIdsByState(VehicleState.AVAILABLE.name());
    }

    @Override
    public Optional<UUID> organizationOf(UUID id) {
        return jpa.findOrganizationIdById(id);
    }

    @Override
    public Optional<Vehicle> findByIdentifier(String identifier) {
        return jpa.findByIdentifier(identifier).map(PostgresVehicleRepository::toDomain);
    }

    @Override
    public List<Vehicle> findAll() {
        return jpa.findAllByOrderByIdentifierAsc().stream()
                .map(PostgresVehicleRepository::toDomain)
                .toList();
    }

    @Override
    public List<Vehicle> findByOrganization(UUID organizationId) {
        return jpa.findByOrganizationIdOrderByIdentifierAsc(organizationId).stream()
                .map(PostgresVehicleRepository::toDomain)
                .toList();
    }

    @Override
    public List<VehicleStatus> findAllStatuses() {
        return jpa.findAllStatusRows().stream()
                .map(r ->
                        new VehicleStatus(
                                r.getId(),
                                VehicleType.valueOf(r.getType()),
                                VehicleState.valueOf(r.getState()),
                                Boolean.TRUE.equals(r.getActive()),
                                r.getOrganizationId()))
                .toList();
    }

    @Override
    public Map<UUID, Integer> countByHub(Collection<UUID> hubIds) {
        Map<UUID, Integer> counts = new HashMap<>();
        if (!hubIds.isEmpty()) {
            for (Object[] row : jpa.countByCurrentHub(hubIds)) {
                counts.put((UUID) row[0], Math.toIntExact((Long) row[1]));
            }
        }
        return counts;
    }

    @Override
    public long countByOrganization(UUID organizationId) {
        return jpa.countByOrganizationId(organizationId);
    }

    private static void copyMutable(Vehicle vehicle, VehicleEntity entity) {
        entity.setType(vehicle.type().name());
        entity.setState(vehicle.state().name());
        entity.setActive(vehicle.active());
        entity.setOrganizationId(vehicle.organizationId());
        entity.setCurrentHubId(vehicle.currentHubId());
        entity.setRelocatingToHubId(vehicle.relocatingToHubId());
        // Replace only when different, so an unchanged edit does not bump the version.
        if (!entity.getAttributes().equals(vehicle.attributes())) {
            entity.getAttributes().clear();
            entity.getAttributes().putAll(vehicle.attributes());
        }
    }

    private static Vehicle toDomain(VehicleEntity entity) {
        return new Vehicle(
                entity.getId(),
                entity.getIdentifier(),
                VehicleType.valueOf(entity.getType()),
                VehicleState.valueOf(entity.getState()),
                entity.isActive(),
                new HashMap<>(entity.getAttributes()),
                entity.getOrganizationId(),
                entity.getCurrentHubId(),
                entity.getRelocatingToHubId(),
                entity.getVersion());
    }
}
