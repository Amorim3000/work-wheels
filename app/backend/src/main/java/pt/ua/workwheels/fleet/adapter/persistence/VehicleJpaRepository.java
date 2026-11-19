package pt.ua.workwheels.fleet.adapter.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VehicleJpaRepository extends JpaRepository<VehicleEntity, UUID> {
    Optional<VehicleEntity> findByIdentifier(String identifier);

    List<VehicleEntity> findAllByOrderByIdentifierAsc();

    List<VehicleEntity> findByOrganizationIdOrderByIdentifierAsc(UUID organizationId);
}
