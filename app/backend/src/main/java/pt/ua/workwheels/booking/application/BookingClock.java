package pt.ua.workwheels.booking.application;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.billing.api.Deposits;
import pt.ua.workwheels.billing.api.ReleaseReason;
import pt.ua.workwheels.booking.domain.TripStartPolicy;
import pt.ua.workwheels.booking.domain.TripStatus;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.organization.api.TenantContext;

/** Opens booking reservations at their start and atomically releases missed bookings. */
@Component
public class BookingClock {
    private static final Logger LOG = LoggerFactory.getLogger(BookingClock.class);

    private record Candidate(UUID bookingId, UUID organizationId, Instant deadline) {}

    private final JdbcClient jdbc;
    private final TripStore trips;
    private final VehicleHubs fleet;
    private final Deposits deposits;
    private final Clock clock;
    private final AtomicLong lagMillis = new AtomicLong();
    private final TransactionTemplate read;
    private final TransactionTemplate write;

    public BookingClock(
            JdbcClient jdbc,
            TripStore trips,
            VehicleHubs fleet,
            Deposits deposits,
            Clock clock,
            PlatformTransactionManager transactions,
            MeterRegistry meters) {
        this.jdbc = jdbc;
        this.trips = trips;
        this.fleet = fleet;
        this.deposits = deposits;
        this.clock = clock;
        Gauge.builder("workwheels.booking.clock.lag", lagMillis, AtomicLong::get)
                .description(
                        "Maximum observed booking start or no-show deadline lag in the latest clock run")
                .baseUnit("milliseconds")
                .register(meters);
        this.read = new TransactionTemplate(transactions);
        this.read.setReadOnly(true);
        this.write = new TransactionTemplate(transactions);
        this.write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Scheduled(fixedDelayString = "${workwheels.booking.clock.interval-ms:15000}")
    public void runOnce() {
        Instant now = clock.instant();
        List<Candidate> due = loadCandidates(now, false);
        List<Candidate> missed = loadCandidates(now, true);
        long lag = 0;
        if (due != null && !due.isEmpty()) {
            Instant earliest =
                    due.stream().map(Candidate::deadline).min(Instant::compareTo).orElse(now);
            lag = Math.max(lag, Math.max(0, Duration.between(earliest, now).toMillis()));
        }
        if (missed != null && !missed.isEmpty()) {
            Instant earliest =
                    missed.stream().map(Candidate::deadline).min(Instant::compareTo).orElse(now);
            lag = Math.max(lag, Math.max(0, Duration.between(earliest, now).toMillis()));
        }
        lagMillis.set(lag);
        if (due != null) due.forEach(c -> process(c, now, false));
        if (missed != null) missed.forEach(c -> process(c, now, true));
    }

    private List<Candidate> loadCandidates(Instant now, boolean noShowSweep) {
        List<Candidate> candidates = new ArrayList<>();
        UUID afterOrganization = null;
        UUID afterId = null;
        while (true) {
            UUID cursorOrganization = afterOrganization;
            UUID cursorId = afterId;
            List<Candidate> page =
                    TenantContext.system(() ->
                            read.execute(status -> {
                                String sql =
                                        noShowSweep
                                                ? "SELECT id, organization_id, no_show_deadline AS due_at FROM booking WHERE status='CONFIRMED' AND no_show_deadline<=? AND (?::uuid IS NULL OR (organization_id,id)>(?,?::uuid)) ORDER BY organization_id,id LIMIT 200"
                                                : "SELECT id, organization_id, start_at AS due_at FROM booking WHERE status='CONFIRMED' AND start_at<=? AND no_show_deadline>? AND (?::uuid IS NULL OR (organization_id,id)>(?,?::uuid)) ORDER BY organization_id,id LIMIT 200";
                                var query = jdbc.sql(sql);
                                if (noShowSweep)
                                    query.params(
                                            Timestamp.from(now),
                                            cursorOrganization,
                                            cursorOrganization,
                                            cursorId);
                                else
                                    query.params(
                                            Timestamp.from(now),
                                            Timestamp.from(now),
                                            cursorOrganization,
                                            cursorOrganization,
                                            cursorId);
                                return query.query((rs, row) ->
                                                new Candidate(
                                                        rs.getObject("id", UUID.class),
                                                        rs.getObject("organization_id", UUID.class),
                                                        rs.getTimestamp("due_at").toInstant()))
                                        .list();
                            }));
            if (page == null || page.isEmpty()) return candidates;
            candidates.addAll(page);
            Candidate last = page.getLast();
            afterOrganization = last.organizationId();
            afterId = last.bookingId();
        }
    }

    private void process(Candidate c, Instant now, boolean noShowSweep) {
        try {
            TenantContext.call(
                    TenantContext.Scope.of(c.organizationId()),
                    () -> {
                        write.executeWithoutResult(status -> {
                            var booking =
                                    jdbc.sql(
                                                    "SELECT id,vehicle_id,no_show_deadline,start_at,status FROM booking WHERE id=? FOR UPDATE")
                                            .param(c.bookingId())
                                            .query((rs, row) ->
                                                    new Object[] {
                                                        rs.getObject("id", UUID.class),
                                                        rs.getObject("vehicle_id", UUID.class),
                                                        rs.getTimestamp("no_show_deadline")
                                                                .toInstant(),
                                                        rs.getTimestamp("start_at").toInstant(),
                                                        rs.getString("status")
                                                    })
                                            .optional()
                                            .orElse(null);
                            if (booking == null || !"CONFIRMED".equals(booking[4])) return;
                            UUID vehicleId = (UUID) booking[1];
                            if (noShowSweep) {
                                var attempt =
                                        trips.findByBooking(c.bookingId())
                                                .flatMap(t -> trips.lockByIdForUpdate(t.id()))
                                                .orElse(null);
                                if (attempt != null
                                        && attempt.status() == TripStatus.STARTING
                                        && !TripStartPolicy.shouldReleaseNoShow(
                                                (Instant) booking[2],
                                                attempt.startRequestedAt(),
                                                now)) return;
                                int changed =
                                        jdbc.sql(
                                                        "UPDATE booking SET status='RELEASED', status_changed_at=?, version=version+1 WHERE id=? AND status='CONFIRMED'")
                                                .params(Timestamp.from(now), c.bookingId())
                                                .update();
                                if (changed == 1) {
                                    fleet.releaseReservation(vehicleId);
                                    if (attempt != null
                                            && attempt.status() == TripStatus.STARTING) {
                                        trips.update(attempt.failStart("BOOKING_RELEASED"));
                                        deposits.requestRelease(
                                                attempt.id(), ReleaseReason.BOOKING_RELEASED);
                                    }
                                }
                            } else if (!now.isBefore((Instant) booking[3])) {
                                fleet.reserve(vehicleId);
                            }
                        });
                        return null;
                    });
        } catch (RuntimeException e) {
            LOG.warn("Booking clock could not process booking {}", c.bookingId(), e);
        }
    }
}
