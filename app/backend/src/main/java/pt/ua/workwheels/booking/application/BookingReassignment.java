package pt.ua.workwheels.booking.application;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.domain.Availability;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingInterval;
import pt.ua.workwheels.booking.domain.BookingStatus;
import pt.ua.workwheels.booking.domain.VehicleSelector;
import pt.ua.workwheels.fleet.api.CandidateVehicle;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.organization.api.TenantContext;

/**
 * Non-transactional orchestrator for {@link #reassignBooking}: binds {@link TenantContext} BEFORE
 * opening {@code REQUIRES_NEW} so {@code TenantTransactionManager.doBegin} applies the booking's
 * organization to PostgreSQL RLS.
 */
@Service
public class BookingReassignment {
    public record Outcome(UUID bookingId, Kind kind, UUID newVehicleId) {
        public enum Kind {
            MOVED,
            KEPT_NO_EQUIVALENT,
            SKIPPED
        }
    }

    private final BookingStore repository;
    private final HubVehicles hubVehicles;
    private final AvailabilityService availabilityService;
    private final MeterRegistry meters;
    private final Clock clock;
    private final TransactionTemplate requiresNewTx;

    public BookingReassignment(
            BookingStore repository,
            HubVehicles hubVehicles,
            AvailabilityService availabilityService,
            MeterRegistry meters,
            Clock clock,
            PlatformTransactionManager txManager) {
        this.repository = repository;
        this.hubVehicles = hubVehicles;
        this.availabilityService = availabilityService;
        this.meters = meters;
        this.clock = clock;
        this.requiresNewTx = new TransactionTemplate(txManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Outcome reassignBooking(UUID organizationId, UUID bookingId, Instant at) {
        Outcome outcome =
                TenantContext.call(
                        TenantContext.Scope.of(organizationId),
                        () ->
                                requiresNewTx.execute(
                                        status -> doReassign(organizationId, bookingId, at)));
        meters.counter("workwheels.booking.reassignment", "outcome", outcome.kind().name())
                .increment();
        return outcome;
    }

    private Outcome doReassign(UUID organizationId, UUID bookingId, Instant at) {
        repository.setLocalLockTimeoutMillis(5_000);
        Optional<Booking> bookingOpt = repository.lockByIdForUpdate(bookingId);
        if (bookingOpt.isEmpty()) {
            return new Outcome(bookingId, Outcome.Kind.SKIPPED, null);
        }
        Booking b = bookingOpt.get();
        if (b.status() != BookingStatus.CONFIRMED || !b.noShowDeadline().isAfter(at)) {
            return new Outcome(bookingId, Outcome.Kind.SKIPPED, null);
        }

        // Lock candidate vehicles ascending by id (old vehicle + hub candidates)
        List<CandidateVehicle> lockedCandidates = hubVehicles.lockByIds(b.hubId(), b.vehicleType());
        Optional<CandidateVehicle> oldOpt =
                lockedCandidates.stream().filter(c -> c.id().equals(b.vehicleId())).findFirst();
        if (oldOpt.isEmpty()) {
            oldOpt = hubVehicles.lockById(b.vehicleId());
        }
        if (oldOpt.isPresent() && isUsableAsIs(oldOpt.get(), b)) {
            return new Outcome(bookingId, Outcome.Kind.SKIPPED, null);
        }

        boolean windowOpen = !b.startAt().isAfter(at);
        BookingInterval blocked = BookingInterval.of(b.startAt(), b.blockedUntil());
        List<Availability.VehicleFacts> facts =
                availabilityService.toVehicleFacts(
                        organizationId, lockedCandidates, blocked, b.startAt(), windowOpen);
        Availability.AssignRequest req =
                new Availability.AssignRequest(
                        organizationId,
                        b.hubId(),
                        b.vehicleType(),
                        blocked,
                        b.startAt(),
                        windowOpen,
                        b.minBatteryPercent(),
                        Set.of(b.vehicleType()),
                        Availability.EligibilityMode.SNAPSHOT);
        Availability.AssignResult result = Availability.assign(req, facts);
        for (VehicleSelector.Candidate candidate : result.ranked()) {
            if (candidate.id().equals(b.vehicleId())) {
                continue;
            }
            try {
                repository.updateVehicle(b.id(), candidate.id());
                return new Outcome(bookingId, Outcome.Kind.MOVED, candidate.id());
            } catch (DataIntegrityViolationException ignored) {
                // 23P01 from an RLS-invisible cross-org booking: try next candidate
            }
        }
        return new Outcome(bookingId, Outcome.Kind.KEPT_NO_EQUIVALENT, null);
    }

    private static boolean isUsableAsIs(CandidateVehicle v, Booking b) {
        return b.organizationId().equals(v.organizationId())
                && b.hubId().equals(v.currentHubId())
                && v.active()
                && !v.relocating()
                && ("AVAILABLE".equals(v.state()) || "RESERVED".equals(v.state()));
    }
}
