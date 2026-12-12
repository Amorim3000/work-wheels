package pt.ua.workwheels.fleet.adapter.persistence;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional on the interface so derived queries also run in a Spring transaction: the tenant
 * scope for row-level security is bound when a transaction begins, and outside one a query sees no
 * tenant rows (ADR 0016).
 */
@Transactional(readOnly = true)
public interface VehicleJpaRepository extends JpaRepository<VehicleEntity, UUID> {
    /**
     * Matches the unique index on lower(identifier): the same canonical form for lookup and
     * uniqueness.
     */
    @Query("select v from VehicleEntity v where lower(v.identifier) = lower(:identifier)")
    Optional<VehicleEntity> findByIdentifier(@Param("identifier") String identifier);

    /** SELECT ... FOR UPDATE: the row stays locked until the caller's transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Transactional
    @Query("select v from VehicleEntity v where v.id = :id")
    Optional<VehicleEntity> findByIdForUpdate(@Param("id") UUID id);

    @Query(
            "select v.id as id, v.type as type, v.state as state, v.active as active,"
                    + " v.organizationId as organizationId from VehicleEntity v where v.id = :id")
    Optional<StatusRow> findAllocationById(@Param("id") UUID id);

    List<VehicleEntity> findAllByOrderByIdentifierAsc();

    List<VehicleEntity> findByOrganizationIdOrderByIdentifierAsc(UUID organizationId);

    /** {@code SELECT … FOR UPDATE}: the vehicle row lock of the XD-17 order. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from VehicleEntity v where v.id = :id")
    Optional<VehicleEntity> findLockedById(@Param("id") UUID id);

    /** Occupancy (D-05): rows {hubId, count}, any state or active flag. */
    @Query(
            "select v.currentHubId, count(v) from VehicleEntity v where v.currentHubId in :hubs group by v.currentHubId")
    List<Object[]> countByCurrentHub(@Param("hubs") Collection<UUID> hubIds);

    /** F (XD-02): every vehicle allocated to the organization, any state or active flag. */
    long countByOrganizationId(UUID organizationId);

    /** One statement for the whole fleet (WW-26 dashboard): no attribute collection is loaded. */
    @Query(
            "select v.id as id, v.type as type, v.state as state, v.active as active,"
                    + " v.organizationId as organizationId from VehicleEntity v")
    List<StatusRow> findAllStatusRows();

    interface StatusRow {
        UUID getId();

        String getType();

        String getState();

        Boolean getActive();

        UUID getOrganizationId();
    }
}
