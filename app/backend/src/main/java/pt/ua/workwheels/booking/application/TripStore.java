package pt.ua.workwheels.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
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

    /**
     * IN_PROGRESS trips whose overdue threshold T = E + (F − 1) × D is at or before {@code now}.
     */
    List<Trip> findOverdue(Instant now);

    /** WW-118: overdue trips, oldest first, to retry a recovery ticket that was not opened. */
    List<Trip> findOverdueStatus(int limit);

    /** WW-118 FR-004a: active or overdue trips whose fault stop S is not recorded yet. */
    List<UUID> activeWithoutOvertimeStop(int limit);

    /** Records S once; false when it was already recorded or the trip is no longer active. */
    boolean recordOvertimeStop(UUID tripId, Instant stoppedAt);

    Optional<Instant> overtimeStoppedAt(UUID tripId);

    List<Trip> history(
            String subject, Instant cursorActualStart, UUID cursorTripId, int limitPlusOne);

    /**
     * WW-89: the owner's finished trips only ({@code COMPLETED}, {@code RECOVERED}), newest first
     * by {@code (actual_start, id)}, filtered in SQL before the limit so a page is never short.
     */
    List<Trip> completedHistory(
            String subject, Instant cursorActualStart, UUID cursorTripId, int limitPlusOne);

    List<Trip> completedBetween(UUID organizationId, Instant from, Instant to);

    /** Attempts the provider refused: the only ones that count towards the cap of three (Q-21). */
    int refusedPayments(UUID bookingId);

    /** Planned length of each booking; a late start shortens the trip, not the booking (BR13). */
    Map<UUID, Duration> bookedDurations(Collection<UUID> bookingIds);

    boolean hasOtherActiveBySubject(String subject, UUID excludedBookingId);
}
