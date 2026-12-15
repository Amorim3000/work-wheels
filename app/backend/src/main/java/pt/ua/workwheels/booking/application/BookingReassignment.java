package pt.ua.workwheels.booking.application;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.api.BookingRelocationReassignment;
import pt.ua.workwheels.booking.api.BookingsPreventRelocationException;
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
public class BookingReassignment implements BookingRelocationReassignment {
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
        List<CandidateVehicle> lockedCandidates =
                hubVehicles.lockByIds(b.hubId(), b.vehicleType(), List.of(b.vehicleId()));
        return reassignLocked(organizationId, b, at, lockedCandidates, false);
    }

    /**
     * Atomic mode for vehicle relocation. The maintenance caller already holds its advisory and
     * ticket locks. This method joins that transaction, locks booking rows first and vehicle rows
     * second, and deliberately refuses the whole operation if a concurrent create is discovered
     * after the vehicle locks or any one booking has no replacement.
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int reassignAllForRelocation(UUID organizationId, UUID vehicleId, Instant at) {
        repository.setLocalLockTimeoutMillis(5_000);
        List<Booking> lockedBookings =
                repository.lockConfirmedForVehicle(organizationId, vehicleId, at);
        Optional<CandidateVehicle> currentVehicle = hubVehicles.candidate(vehicleId);
        if (currentVehicle.isEmpty()
                || !organizationId.equals(currentVehicle.get().organizationId())
                || currentVehicle.get().currentHubId() == null) {
            if (lockedBookings.isEmpty()) {
                return 0;
            }
            throw new BookingsPreventRelocationException();
        }

        UUID hubId = currentVehicle.get().currentHubId();
        String type = currentVehicle.get().type();
        if (lockedBookings.stream()
                .anyMatch(b -> !hubId.equals(b.hubId()) || !type.equals(b.vehicleType()))) {
            throw new BookingsPreventRelocationException();
        }

        List<CandidateVehicle> lockedVehicles =
                hubVehicles.lockByIds(hubId, type, List.of(vehicleId));
        // Keep the database's UUID ordering; PostgreSQL UUID order is not Java UUID natural order.
        List<UUID> initialIds = lockedBookings.stream().map(Booking::id).toList();
        List<UUID> freshIds =
                repository.confirmedBookingIdsForVehicle(organizationId, vehicleId, at);
        if (!initialIds.equals(freshIds)) {
            throw new BookingsPreventRelocationException();
        }

        for (Booking booking : lockedBookings) {
            Outcome outcome = reassignLocked(organizationId, booking, at, lockedVehicles, true);
            if (outcome.kind() != Outcome.Kind.MOVED) {
                throw new BookingsPreventRelocationException();
            }
        }
        return lockedBookings.size();
    }

    private Outcome reassignLocked(
            UUID organizationId,
            Booking b,
            Instant at,
            List<CandidateVehicle> lockedCandidates,
            boolean forceAwayFromCurrentVehicle) {
        if (b.status() != BookingStatus.CONFIRMED || !b.noShowDeadline().isAfter(at)) {
            return new Outcome(b.id(), Outcome.Kind.SKIPPED, null);
        }
        Optional<CandidateVehicle> oldOpt =
                lockedCandidates.stream().filter(c -> c.id().equals(b.vehicleId())).findFirst();
        if (!forceAwayFromCurrentVehicle && oldOpt.isPresent() && isUsableAsIs(oldOpt.get(), b)) {
            return new Outcome(b.id(), Outcome.Kind.SKIPPED, null);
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
                        Availability.EligibilityMode.SNAPSHOT);
        Availability.AssignResult result = Availability.assign(req, facts);
        for (VehicleSelector.Candidate candidate : result.ranked()) {
            if (candidate.id().equals(b.vehicleId())) {
                continue;
            }
            if (repository.updateVehicleWithSavepoint(b.id(), candidate.id())) {
                return new Outcome(b.id(), Outcome.Kind.MOVED, candidate.id());
            }
        }
        return new Outcome(b.id(), Outcome.Kind.KEPT_NO_EQUIVALENT, null);
    }

    private static boolean isUsableAsIs(CandidateVehicle v, Booking b) {
        return b.organizationId().equals(v.organizationId())
                && b.hubId().equals(v.currentHubId())
                && v.active()
                && !v.relocating()
                && ("AVAILABLE".equals(v.state()) || "RESERVED".equals(v.state()));
    }
}
