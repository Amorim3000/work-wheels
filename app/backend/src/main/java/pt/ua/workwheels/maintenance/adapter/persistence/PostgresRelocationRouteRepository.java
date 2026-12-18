package pt.ua.workwheels.maintenance.adapter.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import pt.ua.workwheels.maintenance.domain.RelocationRoute;
import pt.ua.workwheels.maintenance.domain.RelocationRouteRepository;

@Repository
class PostgresRelocationRouteRepository implements RelocationRouteRepository {
    private final RelocationRouteJpaRepository jpa;

    PostgresRelocationRouteRepository(RelocationRouteJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public void insert(RelocationRoute route) {
        RelocationRouteEntity entity = new RelocationRouteEntity();
        entity.setTicketId(route.ticketId());
        entity.setOrganizationId(route.organizationId());
        entity.setOriginHubId(route.originHubId());
        entity.setDestinationHubId(route.destinationHubId());
        jpa.saveAndFlush(entity);
    }

    @Override
    public Optional<RelocationRoute> findByTicketId(UUID ticketId) {
        return jpa.findById(ticketId)
                .map(e ->
                        new RelocationRoute(
                                e.getTicketId(),
                                e.getOrganizationId(),
                                e.getOriginHubId(),
                                e.getDestinationHubId()));
    }
}
