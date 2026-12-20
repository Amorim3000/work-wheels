package pt.ua.workwheels.booking.application;

import java.time.Clock;
import java.util.List;
import java.util.Set;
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
import pt.ua.workwheels.billing.api.HoldStatus;
import pt.ua.workwheels.billing.api.ReleaseReason;
import pt.ua.workwheels.booking.domain.BlockedDecision;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingInterval;
import pt.ua.workwheels.booking.domain.BookingStatus;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStartPolicy;
import pt.ua.workwheels.booking.domain.TripStatus;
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

    /**
     * Refusals after which the attempt cannot become a trip: it ends and its deposit is released in
     * one transaction, so funds are never held without a release path.
     */
    private static final Set<String> ENDS_ATTEMPT =
            Set.of("VEHICLE_UNAVAILABLE", "ACTIVE_TRIP_EXISTS", "BOOKING_RELEASED");

    /**
     * These also cancel the booking an immediate use created, because no vehicle can serve it. A
     * refused deposit is not here: D-03 keeps the booking for retry until no-show (supersedes
     * Q-06).
     */
    private static final Set<String> CANCELS_IMMEDIATE =
            Set.of("VEHICLE_UNAVAILABLE", "ACTIVE_TRIP_EXISTS");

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
            state = tx.execute(status -> prepare(bookingId, subject, immediate));
        } catch (TripStartException e) {
            // No vehicle for an immediate use: no booking, quota or reservation is left behind.
            if (immediate && CANCELS_IMMEDIATE.contains(e.code()))
                endAttempt(bookingId, null, subject, e.code(), true);
            throw e;
        }
        if (state.existingTrip() != null) return new Result(state.existingTrip(), false);
        if (state.paymentAlreadyFailed()) throw refused(state);
        if (state.claim() == null && !state.paymentAlreadySucceeded()) throw pending(state);
        HoldExecutionOutcome payment =
                state.paymentAlreadySucceeded()
                        ? HoldExecutionOutcome.SUCCEEDED
                        : deposits.executeHold(state.claim());
        if (payment == HoldExecutionOutcome.REFUSED) throw refused(state);
        if (payment == HoldExecutionOutcome.NOT_CONFIGURED)
            throw new TripStartException("PAYMENT_NOT_CONFIGURED");
        if (payment == HoldExecutionOutcome.UNRESOLVED)
            endAttempt(
                    state.booking().id(), state.trip().id(), subject, "PAYMENT_UNRESOLVED", false);
        if (payment != HoldExecutionOutcome.SUCCEEDED) throw pending(state);
        try {
            ActivationOutcome activated = tx.execute(status -> activate(state, subject));
            return new Result(activated.trip(), activated.created());
        } catch (DataIntegrityViolationException e) {
            // The unique index decided a race with the employee's other booking. Row-level security
            // hides every row outside a transaction, so the check needs its own.
            boolean lostToOtherTrip =
                    Boolean.TRUE.equals(
                            tx.execute(status ->
                                    trips.hasOtherActiveBySubject(subject, state.booking().id())));
            if (!lostToOtherTrip) throw e;
            endAttempt(
                    state.booking().id(),
                    state.trip().id(),
                    subject,
                    "ACTIVE_TRIP_EXISTS",
                    immediate);
            throw new TripStartException("ACTIVE_TRIP_EXISTS");
        } catch (TripStartException e) {
            if (ENDS_ATTEMPT.contains(e.code()))
                endAttempt(
                        state.booking().id(),
                        state.trip().id(),
                        subject,
                        e.code(),
                        immediate && CANCELS_IMMEDIATE.contains(e.code()));
            if ("PAYMENT_PENDING".equals(e.code())) throw pending(state);
            throw e;
        }
    }

    private TripStartException pending(StartState state) {
        return new TripStartException("PAYMENT_PENDING")
                .withPaymentRetry(state.booking().id(), null, 1);
    }

    private TripStartException refused(StartState state) {
        endAttempt(
                state.booking().id(),
                state.trip().id(),
                state.booking().subject(),
                "PAYMENT_REFUSED",
                false);
        return new TripStartException("PAYMENT_REFUSED")
                .withPaymentRetry(state.booking().id(), state.booking().noShowDeadline(), null);
    }

    private record ActivationOutcome(Trip trip, boolean created) {}

    private record StartState(
            Booking booking,
            Trip trip,
            HoldClaim claim,
            Trip existingTrip,
            boolean paymentAlreadySucceeded,
            boolean paymentAlreadyFailed) {}

    private StartState prepare(UUID bookingId, String subject, boolean immediate) {
        accounts.requireActiveShared(subject);
        Booking booking =
                bookings.lockByIdForUpdate(bookingId)
                        .filter(b -> b.subject().equals(subject))
                        .orElseThrow(() -> new TripStartException("BOOKING_NOT_FOUND"));
        Trip prior = trips.findByBooking(bookingId).orElse(null);
        if (prior != null && prior.isProductTrip()) {
            // An immediate use is repeated under its Idempotency-Key: the same result, even ended.
            if (prior.isActive() || immediate)
                return new StartState(booking, prior, null, prior, true, false);
            throw new TripStartException("BOOKING_ALREADY_USED");
        }
        if (booking.status() == BookingStatus.CANCELLED)
            throw new TripStartException("BOOKING_CANCELLED");
        if (booking.status() == BookingStatus.RELEASED)
            throw new TripStartException("BOOKING_RELEASED");
        if (trips.hasOtherActiveBySubject(subject, bookingId))
            throw new TripStartException("ACTIVE_TRIP_EXISTS");
        if (trips.refusedPayments(bookingId) >= 3)
            throw new TripStartException("START_ATTEMPTS_EXHAUSTED");
        boolean resumesWithinGrace =
                prior != null
                        && prior.status() == TripStatus.STARTING
                        && TripStartPolicy.mayActivate(
                                prior.startRequestedAt(),
                                booking.noShowDeadline(),
                                clock.instant());
        if (!resumesWithinGrace
                && !TripStartPolicy.mayRequest(
                        booking.startAt(), booking.noShowDeadline(), clock.instant())) {
            throw new TripStartException(
                    clock.instant().isBefore(booking.startAt())
                            ? "START_WINDOW_NOT_OPEN"
                            : "BOOKING_RELEASED");
        }
        Trip attempt = prior != null && prior.status() == TripStatus.STARTING ? prior : null;
        HoldStatus held = attempt == null ? HoldStatus.NONE : deposits.holdStatus(attempt.id());
        if (held == HoldStatus.FAILED || held == HoldStatus.CLOSED) {
            // The process stopped after the deposit was decided and before the attempt was: end it
            // now, so the employee gets a new attempt in the same request (plan §2, step 5).
            trips.update(
                    attempt.failStart(
                            held == HoldStatus.FAILED ? "PAYMENT_REFUSED" : "PAYMENT_UNRESOLVED"));
            attempt = null;
            if (trips.refusedPayments(bookingId) >= 3)
                throw new TripStartException("START_ATTEMPTS_EXHAUSTED");
        }
        if (attempt == null && !clock.instant().isBefore(booking.noShowDeadline()))
            throw new TripStartException("BOOKING_RELEASED");
        if (attempt == null) {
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
        if (held == HoldStatus.SUCCEEDED) {
            // The deposit is already held: only the activation is missing, and it picks the
            // vehicle.
            return new StartState(booking, attempt, null, null, true, false);
        }
        Assignment assigned = assignUsableVehicle(booking, attempt, false);
        booking = assigned.booking();
        attempt = assigned.attempt();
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
        if (booking.status() == BookingStatus.CANCELLED)
            throw new TripStartException("BOOKING_CANCELLED");
        if (booking.status() == BookingStatus.RELEASED)
            throw new TripStartException("BOOKING_RELEASED");
        // Another request ended this attempt; the next start opens a new one.
        if (trip.status() != TripStatus.STARTING) throw new TripStartException("PAYMENT_PENDING");
        if (trips.hasOtherActiveBySubject(subject, booking.id()))
            throw new TripStartException("ACTIVE_TRIP_EXISTS");
        if (!TripStartPolicy.mayActivate(
                trip.startRequestedAt(), booking.noShowDeadline(), clock.instant())) {
            throw new TripStartException("BOOKING_RELEASED");
        }
        if (!clock.instant().isBefore(booking.endAt()))
            throw new TripStartException("BOOKING_RELEASED");
        if (deposits.holdStatus(trip.id()) != HoldStatus.SUCCEEDED)
            throw new TripStartException("PAYMENT_PENDING");
        Assignment assigned = assignUsableVehicle(booking, trip, true);
        booking = assigned.booking();
        trip = assigned.attempt();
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

    private record Assignment(Booking booking, Trip attempt) {}

    /**
     * Keeps the booked vehicle while it is usable, otherwise moves booking and attempt to the best
     * equivalent (BR20). The booking is the authority: it may have been reassigned since the
     * attempt was recorded, and the trip must name the vehicle that leaves the hub.
     */
    private Assignment assignUsableVehicle(Booking booking, Trip attempt, boolean activating) {
        UUID selected = selectVehicle(booking, attempt, activating);
        if (selected == null) throw new TripStartException("VEHICLE_UNAVAILABLE");
        if (!selected.equals(booking.vehicleId())) {
            fleet.releaseReservation(booking.vehicleId());
            if (!bookings.updateVehicleWithSavepoint(booking.id(), selected))
                throw new TripStartException("VEHICLE_UNAVAILABLE");
            booking =
                    booking.swapVehicle(
                            selected,
                            hubVehicles
                                    .candidate(selected)
                                    .map(CandidateVehicle::identifier)
                                    .orElseThrow(),
                            booking.vehicleType());
        }
        if (!selected.equals(attempt.vehicleId())) {
            attempt = attempt.replaceVehicleBeforeActivation(selected);
            trips.update(attempt);
        }
        ReservationOutcome reserved = fleet.reserve(selected);
        if (reserved == ReservationOutcome.NOT_APPLICABLE
                || reserved == ReservationOutcome.VEHICLE_NOT_FOUND)
            throw new TripStartException("VEHICLE_UNAVAILABLE");
        return new Assignment(booking, attempt);
    }

    private UUID selectVehicle(Booking booking, Trip attempt, boolean activating) {
        List<CandidateVehicle> locked =
                hubVehicles.lockByIds(
                        booking.hubId(), booking.vehicleType(), List.of(booking.vehicleId()));
        BookingInterval interval = BookingInterval.of(booking.startAt(), booking.blockedUntil());
        CandidateVehicle assigned =
                locked.stream()
                        .filter(v -> v.id().equals(booking.vehicleId()))
                        .findFirst()
                        .orElse(null);
        if (assigned != null
                && eligible(
                        assigned,
                        booking,
                        interval,
                        true,
                        activating && assigned.id().equals(attempt.vehicleId())))
            return assigned.id();
        List<CandidateVehicle> eligible =
                locked.stream()
                        .filter(v -> !v.id().equals(booking.vehicleId()))
                        .filter(v -> eligible(v, booking, interval, false, false))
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
        return ranked.isEmpty() ? null : ranked.getFirst().id();
    }

    private boolean eligible(
            CandidateVehicle v,
            Booking booking,
            BookingInterval interval,
            boolean allowReserved,
            boolean batteryCheckedBeforeHold) {
        if (!booking.organizationId().equals(v.organizationId())
                || !booking.hubId().equals(v.currentHubId())
                || !booking.vehicleType().equals(v.type())
                || !v.active()
                || v.relocating()
                || !("AVAILABLE".equals(v.state())
                        || (allowReserved && "RESERVED".equals(v.state())))
                || bookings.hasVisibleOverlapExcept(v.id(), interval, booking.id())) return false;
        var reading = telemetry.findByVehicleId(v.id()).orElse(null);
        if (BlockedDecision.blocks(
                maintenance.hasUnresolvedBlockingTicket(v.id()),
                reading == null ? List.of() : reading.faultCodes())) return false;
        return batteryCheckedBeforeHold
                || TripStartPolicy.usableBattery(
                        reading, booking.minBatteryPercent(), freshness, clock.instant());
    }

    /**
     * Ends the booking's open attempt, if any, and requests the release of whatever it holds. Every
     * read is inside the transaction: row-level security shows no row outside one.
     */
    private void endAttempt(
            UUID bookingId, UUID attemptId, String subject, String reason, boolean cancelBooking) {
        tx.executeWithoutResult(status -> {
            accounts.requireActiveShared(subject);
            Booking booking =
                    bookings.lockByIdForUpdate(bookingId)
                            .filter(b -> b.subject().equals(subject))
                            .orElse(null);
            if (booking == null) return;
            Trip attempt =
                    trips.findByBooking(bookingId)
                            .flatMap(t -> trips.lockByIdForUpdate(t.id()))
                            .orElse(null);
            // A concurrent start may have replaced this attempt: the newer one is not ours to end.
            if (attemptId != null && (attempt == null || !attemptId.equals(attempt.id()))) return;
            if (attempt != null && attempt.status() != TripStatus.STARTING) attempt = null;
            if (attempt != null)
                trips.update(
                        attempt.failStart(
                                "VEHICLE_UNAVAILABLE".equals(reason) ? "NO_VEHICLE" : reason));
            if (cancelBooking && booking.status() == BookingStatus.CONFIRMED)
                cancelLockedBooking(bookingId, booking.vehicleId());
            if (attempt != null) deposits.requestRelease(attempt.id(), ReleaseReason.START_FAILED);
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
