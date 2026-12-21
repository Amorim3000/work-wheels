package pt.ua.workwheels.booking.application;

import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.booking.domain.Availability;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingDeadlines;
import pt.ua.workwheels.booking.domain.BookingInterval;
import pt.ua.workwheels.booking.domain.BookingRefusalCode;
import pt.ua.workwheels.booking.domain.BookingRequestPolicy;
import pt.ua.workwheels.booking.domain.QuotaPolicy;
import pt.ua.workwheels.booking.domain.RefusalClassifier;
import pt.ua.workwheels.booking.domain.VehicleSelector;
import pt.ua.workwheels.fleet.api.CandidateVehicle;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.organization.api.AccountGuard;
import pt.ua.workwheels.organization.api.DepartmentNotFoundException;
import pt.ua.workwheels.organization.api.DepartmentQuota;
import pt.ua.workwheels.organization.api.MembershipService;
import pt.ua.workwheels.organization.api.UseRules;
import pt.ua.workwheels.organization.api.UseRulesApi;

/**
 * WW-31: moves or resizes a future booking, all or nothing (D-09). The new interval is admitted
 * like a new booking, without the booking itself. Locks in create's order (account, organization,
 * department, booking, vehicles); a change writes no fleet state, so rollback restores everything.
 */
@Service
public class ChangeBooking {
    private static final Logger LOG = LoggerFactory.getLogger(ChangeBooking.class);
    private static final long LOCK_TIMEOUT_MS = 5_000L;

    public record Command(
            UUID bookingId,
            String subject,
            String start,
            BigDecimal durationMinutes,
            Long version) {}

    public record Result(Booking booking, boolean vehicleChanged) {}

    private final BookingStore repository;
    private final TripStore trips;
    private final AccountGuard accountGuard;
    private final MembershipService memberships;
    private final UseRulesApi useRules;
    private final HubVehicles hubVehicles;
    private final AvailabilityService availability;
    private final MeterRegistry meters;
    private final Clock clock;
    private final TransactionTemplate writeTx;

    public ChangeBooking(
            BookingStore repository,
            TripStore trips,
            AccountGuard accountGuard,
            MembershipService memberships,
            UseRulesApi useRules,
            HubVehicles hubVehicles,
            AvailabilityService availability,
            MeterRegistry meters,
            Clock clock,
            PlatformTransactionManager txManager) {
        this.repository = repository;
        this.trips = trips;
        this.accountGuard = accountGuard;
        this.memberships = memberships;
        this.useRules = useRules;
        this.hubVehicles = hubVehicles;
        this.availability = availability;
        this.meters = meters;
        this.clock = clock;
        this.writeTx = new TransactionTemplate(txManager);
    }

    public Result change(Command command) {
        try {
            BookingRequestPolicy.Change change =
                    BookingRequestPolicy.parseChange(
                            command.start(), command.durationMinutes(), now());
            return writeTx.execute(status -> changeInTransaction(command, change));
        } catch (BookingRequestPolicy.ValidationException e) {
            count(e.code());
            throw invalid(e);
        } catch (BookingRefusalException e) {
            count(e.code().name());
            throw e;
        } catch (BookingStateException e) {
            count(e.code());
            throw e;
        } catch (PessimisticLockingFailureException e) {
            count("BUSY");
            throw e;
        }
    }

    private Result changeInTransaction(Command command, BookingRequestPolicy.Change change) {
        repository.setLocalLockTimeoutMillis(LOCK_TIMEOUT_MS);
        accountGuard.requireActiveShared(command.subject());
        memberships
                .bookingDepartmentOf(command.subject())
                .orElseThrow(() ->
                        new AccessDeniedException("Caller has no active EMPLOYEE department"));

        // Unlocked first read: it refuses early and names the department to lock before the row.
        Booking seen = owned(repository.findByIdForOwner(command.bookingId(), command.subject()));
        requireChangeable(seen, command.version(), now());
        DepartmentQuota quota = lockQuota(seen.departmentId());
        Booking booking = owned(repository.lockByIdForOwner(seen.id(), command.subject()));
        Instant now = now();
        requireChangeable(booking, command.version(), now);

        Instant start = change.start() == null ? booking.startAt() : change.start();
        Duration duration =
                change.duration() == null
                        ? Duration.between(booking.startAt(), booking.endAt())
                        : change.duration();
        Instant end = start.plus(duration);
        if (start.equals(booking.startAt()) && end.equals(booking.endAt())) {
            count("NO_OP");
            return new Result(booking, false);
        }
        UseRules rules =
                useRules.rulesFor(booking.organizationId())
                        .orElseThrow(() ->
                                new IllegalStateException("Missing use rules for organization"));
        validate(start, duration, !start.equals(booking.startAt()), rules.maxDuration(), now);

        BookingInterval usage = BookingInterval.of(start, end);
        // Q6: a shorter interval inside the old one takes nothing new from the department.
        boolean contained =
                !start.isBefore(booking.startAt()) && !usage.end().isAfter(booking.quotaEnd());
        if (!contained
                && !QuotaPolicy.admits(
                        repository.overlappingQuotaIntervals(
                                booking.organizationId(),
                                booking.departmentId(),
                                usage,
                                booking.id()),
                        usage,
                        quota.effectiveQuota())) {
            throw refusal(BookingRefusalCode.QUOTA_EXCEEDED);
        }
        Booking changed = assignAndWrite(booking, usage, rules);
        count("ACCEPTED");
        return new Result(changed, !changed.vehicleId().equals(booking.vehicleId()));
    }

    /** Keeps the current vehicle while it fits, otherwise the best equivalent (BR20, D-17). */
    private Booking assignAndWrite(Booking booking, BookingInterval usage, UseRules rules) {
        BookingInterval blocked =
                BookingInterval.of(usage.start(), usage.end().plus(rules.turnaround()));
        List<CandidateVehicle> locked =
                hubVehicles.lockByIds(
                        booking.hubId(), booking.vehicleType(), List.of(booking.vehicleId()));
        Availability.AssignResult assigned =
                Availability.assign(
                        new Availability.AssignRequest(
                                booking.organizationId(),
                                booking.hubId(),
                                booking.vehicleType(),
                                blocked,
                                usage.start(),
                                false,
                                rules.minBatteryPercent(),
                                Availability.EligibilityMode.LIVE),
                        availability.toVehicleFacts(
                                booking.organizationId(),
                                locked,
                                blocked,
                                usage.start(),
                                true,
                                booking.id()));
        if (assigned.ranked().isEmpty()) {
            throw refusal(RefusalClassifier.classify(false, assigned.excluded()));
        }
        Instant noShowDeadline =
                BookingDeadlines.noShowDeadline(usage.start(), usage.end(), rules.noShow())
                        .truncatedTo(ChronoUnit.MICROS);
        Booking.Terms terms =
                new Booking.Terms(
                        rules.version(),
                        (int) rules.maxDuration().toMinutes(),
                        rules.minBatteryPercent(),
                        (int) rules.noShow().toMinutes(),
                        rules.depositAmountCents(),
                        rules.depositCurrency());
        List<VehicleSelector.Candidate> order =
                assigned.ranked().stream()
                        .sorted((a, b) ->
                                Boolean.compare(
                                        b.id().equals(booking.vehicleId()),
                                        a.id().equals(booking.vehicleId())))
                        .toList();
        for (VehicleSelector.Candidate candidate : order) {
            Booking changed =
                    booking.reschedule(
                            candidate.id(),
                            candidate.identifier(),
                            usage,
                            blocked.end(),
                            noShowDeadline,
                            terms);
            if (repository.rescheduleWithSavepoint(changed)) {
                return changed;
            }
        }
        meters.counter("workwheels.booking.exclusion_violations").increment();
        throw refusal(BookingRefusalCode.OVERLAP);
    }

    private static Booking owned(java.util.Optional<Booking> booking) {
        return booking.orElseThrow(
                () -> new BookingNotFoundException("BOOKING_NOT_FOUND", "Booking not found"));
    }

    private void requireChangeable(Booking booking, Long version, Instant now) {
        switch (booking.status()) {
            case CANCELLED ->
                    throw new BookingStateException(
                            "BOOKING_CANCELLED", "The booking is cancelled.");
            case RELEASED -> throw BookingStateException.released();
            case STARTED -> throw BookingStateException.started(booking.id(), trips);
            case CONFIRMED -> {}
        }
        if (!now.isBefore(booking.startAt())) {
            throw new BookingStateException(
                    "BOOKING_WINDOW_OPEN", "The booking has started: start or cancel it.");
        }
        if (version != null && version != booking.version()) {
            throw new BookingStateException(
                    "BOOKING_VERSION_CONFLICT", "The booking changed since it was read.");
        }
    }

    private DepartmentQuota lockQuota(UUID departmentId) {
        try {
            return useRules.lockQuota(departmentId);
        } catch (DepartmentNotFoundException e) {
            LOG.warn("Change refused: the department of the booking no longer exists");
            throw refusal(BookingRefusalCode.QUOTA_EXCEEDED);
        }
    }

    private static void validate(
            Instant start, Duration duration, boolean moved, Duration maxDuration, Instant now) {
        try {
            BookingRequestPolicy.Request request =
                    new BookingRequestPolicy.Request(false, start, duration);
            // An unchanged start was already accepted: no past or lead check on it (Q12).
            if (moved || duration.compareTo(maxDuration) > 0) {
                BookingRequestPolicy.validate(request, maxDuration, now);
            }
        } catch (BookingRequestPolicy.ValidationException e) {
            throw invalid(e);
        }
        // The shared policy rejects past starts but accepts equality for immediate creation.
        if (moved && start.equals(now)) {
            throw new BookingValidationException(
                    "VALIDATION_FAILED",
                    "Validation failed",
                    List.of(
                            new BookingValidationException.FieldError(
                                    "start", "must be in the future")));
        }
    }

    private static BookingValidationException invalid(BookingRequestPolicy.ValidationException e) {
        return new BookingValidationException(
                e.code(),
                e.getMessage(),
                e.fields().stream()
                        .map(f -> new BookingValidationException.FieldError(f.field(), f.message()))
                        .toList());
    }

    private static BookingRefusalException refusal(BookingRefusalCode code) {
        return new BookingRefusalException(
                code,
                switch (code) {
                    case QUOTA_EXCEEDED -> "The department has no free slot for the new interval.";
                    case OVERLAP -> "The new interval overlaps another booking.";
                    case VEHICLE_UNAVAILABLE -> "No vehicle is available for the new interval.";
                },
                AvailabilityService.Alternatives.EMPTY);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private void count(String outcome) {
        meters.counter("workwheels.booking.change", "outcome", outcome).increment();
    }
}
