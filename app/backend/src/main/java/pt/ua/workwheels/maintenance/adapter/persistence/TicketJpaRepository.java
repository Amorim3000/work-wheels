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
}
