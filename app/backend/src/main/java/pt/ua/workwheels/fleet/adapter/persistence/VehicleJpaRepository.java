package pt.ua.workwheels.fleet.adapter.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactional on the interface so derived queries also run in a Spring transaction: the tenant scope for row-level security
 * is bound when a transaction begins, and outside one a query sees no tenant rows (ADR 0016).
 */
@Transactional(readOnly = true)
public interface VehicleJpaRepository extends JpaRepository<VehicleEntity, UUID> {
    Optional<VehicleEntity> findByIdentifier(String identifier);

    List<VehicleEntity> findAllByOrderByIdentifierAsc();

    List<VehicleEntity> findByOrganizationIdOrderByIdentifierAsc(UUID organizationId);
}
