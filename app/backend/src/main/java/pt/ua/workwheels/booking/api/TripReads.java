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
}
