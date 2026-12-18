package pt.ua.workwheels.booking.application;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.billing.api.Deposits;
import pt.ua.workwheels.billing.api.ReleaseReason;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStatus;
import pt.ua.workwheels.fleet.api.VehicleHubs;

@Service
public class BookingCancellation {
    private final BookingStore repository;
    private final TripStore trips;
    private final VehicleHubs fleet;
    private final Deposits deposits;
    private final Clock clock;

    public BookingCancellation(
            BookingStore repository,
            TripStore trips,
            VehicleHubs fleet,
            Deposits deposits,
            Clock clock) {
        this.repository = repository;
        this.trips = trips;
        this.fleet = fleet;
        this.deposits = deposits;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public boolean hasActiveTrip(String subject) {
        return repository.hasActiveTrip(subject);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int cancelAllOf(String subject) {
        var bookings = repository.lockConfirmedForSubject(subject);
        List<Trip> attempts = new ArrayList<>();
        for (var booking : bookings) {
            Trip attempt =
                    trips.findByBooking(booking.id())
                            .flatMap(existing -> trips.lockByIdForUpdate(existing.id()))
                            .filter(trip -> trip.status() == TripStatus.STARTING)
                            .orElse(null);
            if (attempt != null) {
                trips.update(attempt.failStart("ACCOUNT_DEACTIVATED"));
                attempts.add(attempt);
            }
        }
        int cancelled = 0;
        for (var booking : bookings) {
            cancelled += repository.cancelConfirmed(booking.id(), clock.instant());
            fleet.releaseReservation(booking.vehicleId());
        }
        for (Trip attempt : attempts) {
            deposits.requestRelease(attempt.id(), ReleaseReason.START_FAILED);
        }
        return cancelled;
    }
}
