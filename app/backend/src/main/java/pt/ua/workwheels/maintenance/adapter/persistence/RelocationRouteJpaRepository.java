package pt.ua.workwheels.maintenance.adapter.persistence;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RelocationRouteJpaRepository extends JpaRepository<RelocationRouteEntity, UUID> {}
