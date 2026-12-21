package pt.ua.workwheels.booking.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TripReads {
    Optional<TripFacts> activeTripOf(String subject);

    Optional<String> productTripStatusOfBooking(UUID bookingId);

    List<OverdueCandidate> overdueCandidates();

    TripHistoryPage historyOf(
            String subject, Instant cursorActualStart, UUID cursorTripId, int limit);

    /**
     * WW-89: the active or overdue trip of the subject as the employee sees it, with the WW-88
     * {@code returnBy} and warnings (the timing rules stay in booking).
     */
    Optional<TripView> activeTripViewOf(String subject);

    /**
     * WW-89: finished trips only ({@code COMPLETED}, {@code RECOVERED}), newest first by {@code
     * (actualStart, id)}. Unlike {@link #historyOf}, active and overdue trips are filtered in the
     * query before the limit, so a page is full whenever more finished trips exist.
     */
    TripHistoryPage completedHistoryOf(
            String subject, Instant cursorActualStart, UUID cursorTripId, int limit);
}
