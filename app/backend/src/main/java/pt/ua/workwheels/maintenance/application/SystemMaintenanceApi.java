package pt.ua.workwheels.maintenance.application;

import java.util.UUID;
import org.springframework.stereotype.Service;
import pt.ua.workwheels.maintenance.api.MaintenanceApi;
import pt.ua.workwheels.organization.api.TenantContext;

/**
 * Callers of {@link MaintenanceApi} (trip-end jobs, later) have no authenticated tenant, so each
 * call runs in the explicit system scope (ADR 0016). Not @Transactional for the same reason as
 * SystemFleetApi: the scope must be bound before the repository opens its transaction.
 */
@Service
class SystemMaintenanceApi implements MaintenanceApi {
    private final TicketService tickets;

    SystemMaintenanceApi(TicketService tickets) {
        this.tickets = tickets;
    }

    @Override
    public boolean hasUnresolvedBlockingTicket(UUID vehicleId) {
        return TenantContext.system(() -> tickets.hasUnresolvedBlockingTicket(vehicleId));
    }
}
