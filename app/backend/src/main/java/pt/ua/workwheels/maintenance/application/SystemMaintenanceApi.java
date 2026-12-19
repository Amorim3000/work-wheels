package pt.ua.workwheels.maintenance.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.maintenance.api.MaintenanceApi;
import pt.ua.workwheels.organization.api.TenantContext;

/**
 * Callers of {@link MaintenanceApi} (trip-end jobs, later) have no authenticated tenant, so each
 * call runs in the explicit system scope (ADR 0016). Not @Transactional for the same reason as
 * SystemFleetApi: the scope must be bound before the repository opens its transaction.
 */
@Service
class SystemMaintenanceApi implements MaintenanceApi {
    /** History actor of recovery tickets: the overdue job, not a person. */
    public static final String RECOVERY_ACTOR = "overdue-job";

    private final TicketService tickets;
    private final RecoveryTicketStore recovery;
    private final TransactionTemplate tx;

    SystemMaintenanceApi(
            TicketService tickets,
            RecoveryTicketStore recovery,
            PlatformTransactionManager transactions) {
        this.tickets = tickets;
        this.recovery = recovery;
        this.tx = new TransactionTemplate(transactions);
    }

    @Override
    public boolean openRecoveryTicket(UUID vehicleId, UUID tripId) {
        return Boolean.TRUE.equals(
                TenantContext.system(() ->
                        tx.execute(status -> {
                            if (recovery.existsForTrip(tripId)) return false;
                            OpenResult opened =
                                    tickets.open(
                                            new OpenTicketCommand(
                                                    vehicleId,
                                                    "RECOVERY",
                                                    "P1",
                                                    true,
                                                    "RECOVERY",
                                                    "Overdue trip "
                                                            + tripId
                                                            + ": recover the vehicle from the user.",
                                                    RECOVERY_ACTOR));
                            recovery.link(opened.ticket().id(), tripId);
                            return opened.created();
                        })));
    }

    @Override
    public boolean hasUnresolvedBlockingTicketOtherThanRecoveryOf(UUID vehicleId, UUID tripId) {
        return Boolean.TRUE.equals(
                TenantContext.system(() ->
                        tx.execute(
                                status -> recovery.blockedOtherThanRecoveryOf(vehicleId, tripId))));
    }

    @Override
    public boolean closeRecoveryTicketOnReturn(UUID tripId, String returnedBy) {
        return Boolean.TRUE.equals(
                TenantContext.system(() ->
                        tx.execute(status ->
                                tickets.closeRecoveryOnReturn(
                                        recovery.unresolvedForTrip(tripId), returnedBy))));
    }

    @Override
    public Optional<Instant> firstFaultReportedBy(UUID vehicleId, String subject, Instant from) {
        return TenantContext.system(() ->
                tx.execute(status -> recovery.firstFaultReportedBy(vehicleId, subject, from)));
    }

    @Override
    public boolean hasUnresolvedBlockingTicket(UUID vehicleId) {
        return TenantContext.system(() -> tickets.hasUnresolvedBlockingTicket(vehicleId));
    }
}
