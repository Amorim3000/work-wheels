package pt.ua.workwheels.booking.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pt.ua.workwheels.booking.domain.Trip;

/** Persistence port for trip attempts and product trips. */
public interface TripStore {
    Optional<Trip> findById(UUID id);

    Optional<Trip> findByIdForOwner(UUID id, String subject);

    Optional<Trip> findByBooking(UUID bookingId);

    Optional<Trip> lockByIdForUpdate(UUID id);

    void insert(Trip trip);

    void update(Trip trip);

    Optional<Trip> findActiveBySubject(String subject);

    List<Trip> findOverdue(Instant before);

    List<Trip> history(
            String subject, Instant cursorActualStart, UUID cursorTripId, int limitPlusOne);

    List<Trip> completedBetween(UUID organizationId, Instant from, Instant to);

    int failedAttempts(UUID bookingId);

    boolean hasOtherActiveBySubject(String subject, UUID excludedBookingId);
}
