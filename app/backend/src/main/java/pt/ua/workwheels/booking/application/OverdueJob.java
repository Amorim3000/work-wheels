package pt.ua.workwheels.booking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.api.TransitionOutcome;
import pt.ua.workwheels.booking.api.TripLifecycle;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStatus;
import pt.ua.workwheels.maintenance.api.MaintenanceApi;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

/**
 * WW-118 FR-004, FR-004a and FR-005. Every minute, with the injected clock:
 *
 * <ol>
 *   <li>each IN_PROGRESS trip at or past its overdue threshold becomes OVERDUE, one trip per
 *       transaction in its organization's scope (the threshold is applied in SQL before the limit);
 *   <li>each OVERDUE trip gets its RECOVERY ticket, once per trip (retried until it exists);
 *   <li>each active trip whose user reported a fault during it gets its fault stop S when the
 *       readings prove one minute at one GPS position after the report, written once.
 * </ol>
 *
 * Lock order: the trip in its own transaction, then the vehicle and the ticket in maintenance's.
 */
@Component
public class OverdueJob {
    /** R-4 (WW-118 Q-05): one minute at one position after the fault report. */
    static final Duration STATIONARY_PROOF = OvertimeStops.STATIONARY_PROOF;

    private static final Logger LOG = LoggerFactory.getLogger(OverdueJob.class);
    private static final int BATCH = 200;

    private final TripStore trips;
    private final TripLifecycle lifecycle;
    private final MaintenanceApi maintenance;
    private final LatestTelemetryQuery telemetry;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final TransactionTemplate read;

    public OverdueJob(
            TripStore trips,
            TripLifecycle lifecycle,
            MaintenanceApi maintenance,
            LatestTelemetryQuery telemetry,
            Clock clock,
            PlatformTransactionManager transactions) {
        this.trips = trips;
        this.lifecycle = lifecycle;
        this.maintenance = maintenance;
        this.telemetry = telemetry;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactions);
        this.read = new TransactionTemplate(transactions);
        this.read.setReadOnly(true);
    }

    @Scheduled(
            fixedDelayString = "${work-wheels.booking.overdue-interval-ms:60000}",
            initialDelayString = "${work-wheels.booking.overdue-interval-ms:60000}")
    public void runOnce() {
        Instant now = clock.instant();
        markOverdue(now);
        openRecoveryTickets();
        recordOvertimeStops(now);
    }

    void markOverdue(Instant now) {
        List<Trip> due = system(() -> trips.findOverdue(now));
        for (Trip trip : due) {
            try {
                TransitionOutcome outcome =
                        inTrip(trip.organizationId(), () -> lifecycle.markOverdue(trip.id()));
                if (outcome == TransitionOutcome.TRANSITIONED)
                    LOG.info("Trip {} is overdue", trip.id());
            } catch (RuntimeException e) {
                LOG.warn("Overdue transition of trip {} failed ({})", trip.id(), e.toString());
            }
        }
    }

    void openRecoveryTickets() {
        for (Trip trip : system(() -> trips.findOverdueStatus(BATCH))) {
            try {
                if (openIfStillOverdue(trip.id()))
                    LOG.info("Recovery ticket opened for overdue trip {}", trip.id());
            } catch (RuntimeException e) {
                LOG.warn("Recovery ticket of trip {} not opened yet ({})", trip.id(), e.toString());
            }
        }
    }

    /**
     * Review of 20 Dec (#181): the trip is locked and read again before its recovery ticket opens,
     * so a return that wins the race never leaves a blocking ticket behind. The ticket joins this
     * transaction; the return waits for it and then closes it.
     */
    private boolean openIfStillOverdue(UUID tripId) {
        return Boolean.TRUE.equals(
                TenantContext.system(() ->
                        tx.execute(status ->
                                trips.lockByIdForUpdate(tripId)
                                        .filter(t -> t.status() == TripStatus.OVERDUE)
                                        .map(t ->
                                                maintenance.openRecoveryTicket(
                                                        t.vehicleId(), t.id()))
                                        .orElse(false))));
    }

    void recordOvertimeStops(Instant now) {
        for (UUID id : system(() -> trips.activeWithoutOvertimeStop(BATCH * 5))) {
            try {
                Optional<Trip> found = system(() -> trips.findById(id));
                if (found.isEmpty() || found.get().actualStart() == null) continue;
                Trip trip = found.get();
                Optional<Instant> stop = OvertimeStops.evaluate(maintenance, telemetry, trip, now);
                if (stop.isPresent()
                        && Boolean.TRUE.equals(
                                inTrip(
                                        trip.organizationId(),
                                        () -> trips.recordOvertimeStop(trip.id(), stop.get()))))
                    LOG.info("Overtime of trip {} stops at {}", trip.id(), stop.get());
            } catch (RuntimeException e) {
                LOG.warn("Overtime stop of trip {} not evaluated ({})", id, e.toString());
            }
        }
    }

    private <T> T system(Supplier<T> work) {
        return TenantContext.system(() -> read.execute(status -> work.get()));
    }

    private <T> T inTrip(UUID organizationId, Supplier<T> work) {
        return TenantContext.call(
                TenantContext.Scope.of(organizationId), () -> tx.execute(status -> work.get()));
    }
}
