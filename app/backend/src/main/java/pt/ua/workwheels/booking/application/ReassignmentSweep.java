package pt.ua.workwheels.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.organization.api.TenantContext;

@Component
public class ReassignmentSweep {
    private static final Logger LOG = LoggerFactory.getLogger(ReassignmentSweep.class);

    private final BookingStore repository;
    private final BookingReassignment reassignment;
    private final Clock clock;
    private final TransactionTemplate systemReadOnlyTx;

    public ReassignmentSweep(
            BookingStore repository,
            BookingReassignment reassignment,
            Clock clock,
            PlatformTransactionManager txManager) {
        this.repository = repository;
        this.reassignment = reassignment;
        this.clock = clock;
        this.systemReadOnlyTx = new TransactionTemplate(txManager);
        this.systemReadOnlyTx.setReadOnly(true);
    }

    @Scheduled(fixedDelayString = "${work-wheels.booking.reassignment-sweep-ms:60000}")
    public void runOnce() {
        Instant now = clock.instant();
        List<BookingStore.ReassignableBooking> targets =
                TenantContext.system(() ->
                        systemReadOnlyTx.execute(
                                status -> repository.findWithdrawnConfirmedBookings(now)));
        if (targets == null) {
            return;
        }
        for (BookingStore.ReassignableBooking target : targets) {
            try {
                reassignment.reassignBooking(target.organizationId(), target.id(), now);
            } catch (RuntimeException e) {
                LOG.warn(
                        "Failed to reassign booking {} in organization {}: {}",
                        target.id(),
                        target.organizationId(),
                        e.toString());
            }
        }
    }
}
