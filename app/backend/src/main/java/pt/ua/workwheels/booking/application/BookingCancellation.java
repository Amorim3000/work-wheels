package pt.ua.workwheels.booking.application;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.billing.api.Deposits;
import pt.ua.workwheels.billing.api.ReleaseReason;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStatus;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.fleet.api.VehicleHubs;

@Service
public class BookingCancellation {
    private final BookingStore repository;
    private final TripStore trips;
    private final VehicleHubs fleet;
    private final HubVehicles vehicles;
    private final Deposits deposits;
    private final Clock clock;

    public BookingCancellation(
            BookingStore repository,
            TripStore trips,
            VehicleHubs fleet,
            HubVehicles vehicles,
            Deposits deposits,
            Clock clock) {
        this.repository = repository;
        this.trips = trips;
        this.fleet = fleet;
        this.vehicles = vehicles;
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
            trips.findByBooking(booking.id())
                    .flatMap(existing -> trips.lockByIdForUpdate(existing.id()))
                    .filter(trip -> trip.status() == TripStatus.STARTING)
                    .ifPresent(attempts::add);
        }
        // Every vehicle before any booking write, in the order PostgreSQL sorts uuids: create
        // locks its candidates in that order and then waits for booking rows.
        List<UUID> vehicleIds =
                bookings.stream()
                        .map(booking -> booking.vehicleId())
                        .distinct()
                        .sorted(Comparator.comparing(UUID::toString))
                        .toList();
        vehicleIds.forEach(vehicles::lockById);
        attempts.forEach(attempt -> trips.update(attempt.failStart("ACCOUNT_DEACTIVATED")));
        int cancelled = 0;
        for (var booking : bookings) {
            cancelled += repository.cancelConfirmed(booking.id(), clock.instant());
        }
        // A RESERVED belongs to whichever booking has its window open, which may be someone else's.
        for (UUID vehicleId : vehicleIds) {
            if (!repository.hasOpenConfirmedBooking(vehicleId, clock.instant())) {
                fleet.releaseReservation(vehicleId);
            }
        }
        for (Trip attempt : attempts) {
            deposits.requestRelease(attempt.id(), ReleaseReason.START_FAILED);
        }
        return cancelled;
    }
}
