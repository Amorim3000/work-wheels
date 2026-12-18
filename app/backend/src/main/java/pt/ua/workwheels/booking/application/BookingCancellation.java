package pt.ua.workwheels.booking.application;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.billing.api.Deposits;
import pt.ua.workwheels.billing.api.ReleaseReason;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.CancelReason;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStatus;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.fleet.api.VehicleHubs;

/**
 * The one place a CONFIRMED booking becomes CANCELLED: by its owner (WW-31) or because the person
 * can no longer travel (the port of deactivation and role removal). Lock order for one or many:
 * bookings ascending, their STARTING attempts, vehicles ascending, then writes, the ledger last. No
 * department lock (cancelling only lowers usage) and, for the owner, no account lock (Q15(a)).
 */
@Service
public class BookingCancellation {
    private static final long LOCK_TIMEOUT_MS = 5_000L;

    private final BookingStore repository;
    private final TripStore trips;
    private final VehicleHubs fleet;
    private final HubVehicles vehicles;
    private final Deposits deposits;
    private final MeterRegistry meters;
    private final Clock clock;

    public BookingCancellation(
            BookingStore repository,
            TripStore trips,
            VehicleHubs fleet,
            HubVehicles vehicles,
            Deposits deposits,
            MeterRegistry meters,
            Clock clock) {
        this.repository = repository;
        this.trips = trips;
        this.fleet = fleet;
        this.vehicles = vehicles;
        this.deposits = deposits;
        this.meters = meters;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public boolean hasActiveTrip(String subject) {
        return repository.hasActiveTrip(subject);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int cancelAllOf(String subject) {
        int cancelled =
                cancel(
                        repository.lockConfirmedForSubject(subject),
                        CancelReason.PERSON_UNAVAILABLE,
                        "ACCOUNT_DEACTIVATED",
                        ReleaseReason.START_FAILED,
                        now());
        meters.summary("workwheels.booking.cancel.batch").record(cancelled);
        return cancelled;
    }

    /**
     * Free until the trip starts (Q1); repeating it answers the same booking and changes nothing.
     */
    @Transactional
    public Booking cancelOne(UUID bookingId, String subject) {
        repository.setLocalLockTimeoutMillis(LOCK_TIMEOUT_MS);
        Booking booking =
                repository
                        .lockByIdForOwner(bookingId, subject)
                        .orElseThrow(() ->
                                new BookingNotFoundException(
                                        "BOOKING_NOT_FOUND", "Booking not found"));
        switch (booking.status()) {
            case CANCELLED -> {
                count("REPLAY");
                return booking;
            }
            case RELEASED -> {
                count("BOOKING_RELEASED");
                throw BookingStateException.released();
            }
            case STARTED -> {
                BookingStateException refusal = BookingStateException.started(bookingId, trips);
                count(refusal.code());
                throw refusal;
            }
            case CONFIRMED -> {}
        }
        Instant now = now();
        cancel(
                List.of(booking),
                CancelReason.USER,
                "BOOKING_CANCELLED",
                ReleaseReason.BOOKING_CANCELLED,
                now);
        count("CANCELLED");
        return booking.cancel(now, CancelReason.USER);
    }

    /** The bookings arrive locked, in ascending id order. */
    private int cancel(
            List<Booking> bookings,
            CancelReason reason,
            String attemptFailure,
            ReleaseReason release,
            Instant now) {
        List<Trip> attempts = new ArrayList<>();
        for (Booking booking : bookings) {
            trips.findByBooking(booking.id())
                    .flatMap(existing -> trips.lockByIdForUpdate(existing.id()))
                    .filter(trip -> trip.status() == TripStatus.STARTING)
                    .ifPresent(attempts::add);
        }
        // Every vehicle before any booking write, in the order PostgreSQL sorts uuids: create and
        // change lock their candidates in that order and then wait for booking rows.
        List<UUID> vehicleIds =
                bookings.stream()
                        .map(Booking::vehicleId)
                        .distinct()
                        .sorted(Comparator.comparing(UUID::toString))
                        .toList();
        vehicleIds.forEach(vehicles::lockById);
        attempts.forEach(attempt -> trips.update(attempt.failStart(attemptFailure)));
        int cancelled = 0;
        for (Booking booking : bookings) {
            cancelled += repository.cancelConfirmed(booking.id(), reason, now);
        }
        // A RESERVED belongs to whichever booking has its window open, which may be someone else's.
        for (UUID vehicleId : vehicleIds) {
            if (!repository.hasOpenConfirmedBooking(vehicleId, now)) {
                fleet.releaseReservation(vehicleId);
            }
        }
        attempts.forEach(attempt -> deposits.requestRelease(attempt.id(), release));
        return cancelled;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private void count(String outcome) {
        meters.counter("workwheels.booking.cancel", "outcome", outcome).increment();
    }
}
