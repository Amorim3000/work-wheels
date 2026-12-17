package pt.ua.workwheels.maintenance.adapter.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional on the interface so derived queries also run in a Spring transaction: the tenant
 * scope for row-level security is bound when a transaction begins (ADR 0016).
 */
@Transactional(readOnly = true)
public interface TicketJpaRepository extends JpaRepository<TicketEntity, UUID> {
    @Query(
            "select t from TicketEntity t where t.vehicleId = :vehicleId and t.faultCategory = :category and t.status <> 'RESOLVED'")
    Optional<TicketEntity> findUnresolved(
            @Param("vehicleId") UUID vehicleId, @Param("category") String category);

    @Query("select t from TicketEntity t where t.status <> 'RESOLVED'")
    List<TicketEntity> findAllUnresolved();

    @Query(
            "select t from TicketEntity t where t.assigneeSubject = :subject and t.status <> 'RESOLVED'")
    List<TicketEntity> findUnresolvedAssignedTo(@Param("subject") String subject);

    @Query(
            "select count(t) > 0 from TicketEntity t where t.vehicleId = :vehicleId and t.blocking = true and t.status <> 'RESOLVED'")
    boolean existsUnresolvedBlocking(@Param("vehicleId") UUID vehicleId);

    @Query(
            "select count(t) > 0 from TicketEntity t where t.vehicleId = :vehicleId and t.status <> 'RESOLVED'")
    boolean existsUnresolved(@Param("vehicleId") UUID vehicleId);

    @Query(
            "select count(t) > 0 from TicketEntity t where t.vehicleId = :vehicleId and t.kind = 'RELOCATION' and t.status <> 'RESOLVED'")
    boolean existsOpenRelocation(@Param("vehicleId") UUID vehicleId);

    @Query("select distinct t.vehicleId from TicketEntity t where t.status <> 'RESOLVED'")
    List<UUID> findVehicleIdsWithUnresolved();

    /**
     * A PostgreSQL advisory lock held until the surrounding transaction ends. Every ticket write of
     * the vehicle takes it (W116-F-26, decision E6; W35-D8), and so does the decision to release
     * the vehicle. The first key names the purpose, the second is the vehicle (a hash collision
     * only makes two vehicles wait for each other, never skips the lock).
     */
    @Transactional
    @Query(
            value =
                    "select count(*) from (select pg_advisory_xact_lock(:purpose, :vehicle)) as held",
            nativeQuery = true)
    long lockVehicle(@Param("purpose") int purpose, @Param("vehicle") int vehicle);
}
