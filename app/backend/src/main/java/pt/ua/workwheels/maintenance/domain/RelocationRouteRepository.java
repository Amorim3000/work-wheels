package pt.ua.workwheels.maintenance.domain;

import java.util.Optional;
import java.util.UUID;

/** Port. A route is stored once, with its ticket, and never changes. */
public interface RelocationRouteRepository {
    void insert(RelocationRoute route);

    Optional<RelocationRoute> findByTicketId(UUID ticketId);
}
