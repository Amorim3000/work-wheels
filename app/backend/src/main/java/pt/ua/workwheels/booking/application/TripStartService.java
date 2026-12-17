package pt.ua.workwheels.booking.application;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.billing.api.DepositRequest;
import pt.ua.workwheels.billing.api.Deposits;
import pt.ua.workwheels.billing.api.HoldClaim;
import pt.ua.workwheels.billing.api.HoldExecutionOutcome;
import pt.ua.workwheels.billing.api.HoldPreparation;
import pt.ua.workwheels.booking.domain.BlockedDecision;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingInterval;
import pt.ua.workwheels.booking.domain.BookingStatus;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStartPolicy;
import pt.ua.workwheels.booking.domain.VehicleSelector;
import pt.ua.workwheels.fleet.api.CandidateVehicle;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.fleet.api.ReservationOutcome;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.maintenance.api.MaintenanceApi;
import pt.ua.workwheels.organization.api.AccountGuard;
import pt.ua.workwheels.telemetry.api.FreshnessPolicy;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

/** Booking start protocol: intent in Tx1, provider without locks, activation in Tx2. */
@Service
public class TripStartService {
    public record Result(Trip trip, boolean created) {}

    private final BookingStore bookings;
    private final TripStore trips;
    private final VehicleHubs fleet;
    private final Deposits deposits;
    private final AccountGuard accounts;
    private final MaintenanceApi maintenance;
    private final LatestTelemetryQuery telemetry;
    private final FreshnessPolicy freshness;
    private final HubVehicles hubVehicles;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final TransactionTemplate tx;

    public TripStartService(
            BookingStore bookings,
            TripStore trips,
            VehicleHubs fleet,
            Deposits deposits,
            AccountGuard accounts,
            MaintenanceApi maintenance,
            LatestTelemetryQuery telemetry,
            FreshnessPolicy freshness,
            HubVehicles hubVehicles,
            JdbcClient jdbc,
            Clock clock,
            PlatformTransactionManager transactions) {
        this.bookings = bookings;
        this.trips = trips;
        this.fleet = fleet;
        this.deposits = deposits;
        this.accounts = accounts;
        this.maintenance = maintenance;
        this.telemetry = telemetry;
        this.freshness = freshness;
        this.hubVehicles = hubVehicles;
        this.jdbc = jdbc;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactions);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Result start(UUID bookingId, String subject) {
        return start(bookingId, subject, false);
    }

    public Result start(UUID bookingId, String subject, boolean immediate) {
        StartState state;
        try {
            state = tx.execute(status -> prepare(bookingId, subject));
        } catch (TripStartException e) {
            if (immediate && "VEHICLE_UNAVAILABLE".equals(e.code()))
                cancelImmediate(bookingId, subject);
            throw e;
        }
        if (state == null) throw new IllegalStateException("start preparation returned no state");
        if (state.existingTrip() != null && state.existingTrip().isProductTrip())
            return new Result(state.existingTrip(), false);
        if (state.paymentAlreadyFailed()) {
            failAttempt(state.trip().id(), "PAYMENT_REFUSED", immediate);
            throw new TripStartException("PAYMENT_REFUSED");
        }
        if (state.claim() == null && !state.paymentAlreadySucceeded())
            throw new TripStartException("PAYMENT_PENDING");
        HoldExecutionOutcome payment =
                state.paymentAlreadySucceeded()
                        ? HoldExecutionOutcome.SUCCEEDED
                        : deposits.executeHold(state.claim());
        if (payment == HoldExecutionOutcome.REFUSED) {
            failAttempt(state.trip().id(), "PAYMENT_REFUSED", immediate);
            throw new TripStartException("PAYMENT_REFUSED");
        }
        if (payment == HoldExecutionOutcome.NOT_CONFIGURED)
            throw new TripStartException("PAYMENT_NOT_CONFIGURED");
        if (payment != HoldExecutionOutcome.SUCCEEDED)
            throw new TripStartException("PAYMENT_PENDING");
        ActivationOutcome activated;
        try {
            activated = tx.execute(status -> activate(state, subject));
        } catch (DataIntegrityViolationException e) {
            if (trips.hasOtherActiveBySubject(subject, state.booking().id()))
                throw new TripStartException("ACTIVE_TRIP_EXISTS");
            throw e;
        }
        if (activated == null) throw new IllegalStateException("trip activation returned no state");
        return new Result(activated.trip(), activated.created());
    }

    private record ActivationOutcome(Trip trip, boolean created) {}

    private record StartState(
            Booking booking,
            Trip trip,
            HoldClaim claim,
            Trip existingTrip,
            boolean paymentAlreadySucceeded,
            boolean paymentAlreadyFailed) {}

    private StartState prepare(UUID bookingId, String subject) {
        accounts.requireActiveShared(subject);
        Booking booking =
                bookings.lockByIdForUpdate(bookingId)
                        .filter(b -> b.subject().equals(subject))
                        .orElseThrow(() -> new TripStartException("BOOKING_NOT_FOUND"));
        Trip prior = trips.findByBooking(bookingId).orElse(null);
        if (prior != null && prior.isProductTrip())
            return new StartState(booking, prior, null, prior, true, false);
        if (booking.status() == BookingStatus.CANCELLED)
            throw new TripStartException("BOOKING_CANCELLED");
        if (booking.status() == BookingStatus.RELEASED)
            throw new TripStartException("BOOKING_RELEASED");
        if (trips.hasOtherActiveBySubject(subject, bookingId))
            throw new TripStartException("ACTIVE_TRIP_EXISTS");
        if (trips.failedAttempts(bookingId) >= 3)
            throw new TripStartException("START_ATTEMPTS_EXHAUSTED");
        if (!TripStartPolicy.mayRequest(
                booking.startAt(), booking.noShowDeadline(), clock.instant())) {
            throw new TripStartException(
                    clock.instant().isBefore(booking.startAt())
                            ? "START_WINDOW_NOT_OPEN"
                            : "BOOKING_RELEASED");
        }
        Trip attempt = prior;
        if (attempt == null
                || attempt.status() != pt.ua.workwheels.booking.domain.TripStatus.STARTING) {
            attempt =
                    Trip.starting(
                            UUID.randomUUID(),
                            booking.organizationId(),
                            booking.id(),
                            subject,
                            booking.departmentId(),
                            booking.vehicleId(),
                            clock.instant());
            trips.insert(attempt);
        }
        UUID selectedVehicle = selectVehicle(booking, attempt.vehicleId(), prior != null);
        if (selectedVehicle == null) throw new TripStartException("VEHICLE_UNAVAILABLE");
        if (!selectedVehicle.equals(booking.vehicleId())) {
            fleet.releaseReservation(booking.vehicleId());
            if (!bookings.updateVehicleWithSavepoint(booking.id(), selectedVehicle)) {
                throw new TripStartException("VEHICLE_UNAVAILABLE");
            }
            booking =
                    booking.swapVehicle(
                            selectedVehicle,
                            hubVehicles
                                    .candidate(selectedVehicle)
                                    .map(CandidateVehicle::identifier)
                                    .orElseThrow(),
                            booking.vehicleType());
            attempt = attempt.replaceVehicleBeforeHold(selectedVehicle);
            trips.update(attempt);
        }
        ReservationOutcome reserved = fleet.reserve(booking.vehicleId());
        if (reserved == ReservationOutcome.NOT_APPLICABLE
                || reserved == ReservationOutcome.VEHICLE_NOT_FOUND) {
            throw new TripStartException("VEHICLE_UNAVAILABLE");
        }
        HoldPreparation hold =
                deposits.prepareHold(
                        new DepositRequest(
                                attempt.id(),
                                booking.organizationId(),
                                booking.departmentId(),
                                booking.depositCents(),
                                booking.depositCurrency()));
        return new StartState(
                booking,
                attempt,
                hold.claim(),
                null,
                hold.outcome() == HoldPreparation.Outcome.ALREADY_SUCCEEDED,
                hold.outcome() == HoldPreparation.Outcome.ALREADY_FAILED);
    }

    private ActivationOutcome activate(StartState state, String subject) {
        accounts.requireActiveShared(subject);
        Booking booking =
                bookings.lockByIdForUpdate(state.booking().id())
                        .filter(b -> b.subject().equals(subject))
                        .orElseThrow(() -> new TripStartException("BOOKING_NOT_FOUND"));
        Trip trip =
                trips.lockByIdForUpdate(state.trip().id())
                        .orElseThrow(() -> new IllegalStateException("trip attempt disappeared"));
        if (trip.isProductTrip()) return new ActivationOutcome(trip, false);
        if (booking.status() == BookingStatus.CANCELLED
                || trip.status() != pt.ua.workwheels.booking.domain.TripStatus.STARTING) {
            throw new TripStartException("BOOKING_CANCELLED");
        }
        if (trips.hasOtherActiveBySubject(subject, booking.id()))
            throw new TripStartException("ACTIVE_TRIP_EXISTS");
        if (!TripStartPolicy.mayActivate(
                trip.startRequestedAt(), booking.noShowDeadline(), clock.instant())) {
            throw new TripStartException("BOOKING_RELEASED");
        }
        CandidateVehicle vehicle = hubVehicles.lockById(booking.vehicleId()).orElse(null);
        if (vehicle == null
                || !booking.organizationId().equals(vehicle.organizationId())
                || !booking.hubId().equals(vehicle.currentHubId())
                || vehicle.relocating()
                || !vehicle.active()
                || !("RESERVED".equals(vehicle.state()) || "AVAILABLE".equals(vehicle.state()))) {
            throw new TripStartException("VEHICLE_UNAVAILABLE");
        }
        if (maintenance.hasUnresolvedBlockingTicket(booking.vehicleId())
                || telemetry
                        .findByVehicleId(booking.vehicleId())
                        .map(reading -> BlockedDecision.blocks(false, reading.faultCodes()))
                        .orElse(false)) {
            throw new TripStartException("VEHICLE_UNAVAILABLE");
        }
        ReservationOutcome left = fleet.leaveHubForTrip(booking.vehicleId());
        if (left != ReservationOutcome.APPLIED) throw new TripStartException("VEHICLE_UNAVAILABLE");
        Trip active = trip.activate(clock.instant(), booking.endAt(), booking.hubId(), true);
        trips.update(active);
        if (booking.status() == BookingStatus.CONFIRMED) {
            jdbc.sql(
                            "UPDATE booking SET status='STARTED', status_changed_at=?, version=version+1 WHERE id=? AND status='CONFIRMED'")
                    .params(java.sql.Timestamp.from(clock.instant()), booking.id())
                    .update();
        }
        return new ActivationOutcome(active, true);
    }

    private UUID selectVehicle(Booking booking, UUID attemptedVehicle, boolean fixedAttempt) {
        List<CandidateVehicle> locked =
                hubVehicles.lockByIds(
                        booking.hubId(),
                        booking.vehicleType(),
                        List.of(booking.vehicleId(), attemptedVehicle));
        BookingInterval interval = BookingInterval.of(booking.startAt(), booking.blockedUntil());
        if (fixedAttempt) {
            return locked.stream()
                    .filter(v -> v.id().equals(attemptedVehicle))
                    .filter(v -> eligible(v, booking, interval, true))
                    .map(CandidateVehicle::id)
                    .findFirst()
                    .orElse(null);
        }
        CandidateVehicle assigned =
                locked.stream()
                        .filter(v -> v.id().equals(booking.vehicleId()))
                        .findFirst()
                        .orElse(null);
        if (assigned != null && eligible(assigned, booking, interval, true)) return assigned.id();
        List<CandidateVehicle> eligible =
                locked.stream()
                        .filter(v -> !v.id().equals(booking.vehicleId()))
                        .filter(v -> eligible(v, booking, interval, false))
                        .toList();
        var ids = eligible.stream().map(CandidateVehicle::id).toList();
        var previous =
                bookings.previousBookingByVehicle(booking.organizationId(), ids, booking.startAt());
        var readings = telemetry.findByVehicleIds(ids);
        var ranked =
                VehicleSelector.rank(
                        eligible.stream()
                                .map(v -> {
                                    var reading = readings.get(v.id());
                                    var facts = previous.get(v.id());
                                    java.time.Duration gap =
                                            facts == null
                                                    ? null
                                                    : java.time.Duration.between(
                                                            facts.blockedUntil(),
                                                            booking.startAt());
                                    return new VehicleSelector.Candidate(
                                            v.id(),
                                            v.identifier(),
                                            gap,
                                            reading == null ? null : reading.batteryPercent(),
                                            reading == null);
                                })
                                .toList());
        for (VehicleSelector.Candidate candidate : ranked) {
            return candidate.id();
        }
        return null;
    }

    private boolean eligible(
            CandidateVehicle v, Booking booking, BookingInterval interval, boolean allowReserved) {
        if (!booking.organizationId().equals(v.organizationId())
                || !booking.hubId().equals(v.currentHubId())
                || !booking.vehicleType().equals(v.type())
                || !v.active()
                || v.relocating()
                || !("AVAILABLE".equals(v.state())
                        || (allowReserved && "RESERVED".equals(v.state())))
                || bookings.hasVisibleOverlapExcept(v.id(), interval, booking.id())) return false;
        var reading = telemetry.findByVehicleId(v.id()).orElse(null);
        return TripStartPolicy.usableBattery(
                reading, booking.minBatteryPercent(), freshness, clock.instant());
    }

    private void failAttempt(UUID tripId, String reason, boolean immediate) {
        Trip visible = trips.findById(tripId).orElse(null);
        if (visible == null) return;
        tx.executeWithoutResult(status -> {
            accounts.requireActiveShared(visible.subject());
            bookings.lockByIdForUpdate(visible.bookingId());
            trips.lockByIdForUpdate(tripId)
                    .ifPresent(trip -> {
                        if (trip.status() == pt.ua.workwheels.booking.domain.TripStatus.STARTING) {
                            trips.update(trip.failStart(reason));
                            if (immediate)
                                cancelLockedBooking(visible.bookingId(), trip.vehicleId());
                            deposits.requestRelease(
                                    trip.id(),
                                    pt.ua.workwheels.billing.api.ReleaseReason.START_FAILED);
                        }
                    });
        });
    }

    private void cancelImmediate(UUID bookingId, String subject) {
        tx.executeWithoutResult(status -> {
            accounts.requireActiveShared(subject);
            Booking booking = bookings.lockByIdForUpdate(bookingId).orElse(null);
            if (booking != null && booking.status() == BookingStatus.CONFIRMED)
                cancelLockedBooking(bookingId, booking.vehicleId());
        });
    }

    private void cancelLockedBooking(UUID bookingId, UUID vehicleId) {
        jdbc.sql(
                        "UPDATE booking SET status='CANCELLED', cancel_reason='USER', status_changed_at=?, version=version+1 WHERE id=? AND status='CONFIRMED'")
                .params(java.sql.Timestamp.from(clock.instant()), bookingId)
                .update();
        fleet.releaseReservation(vehicleId);
    }
}
