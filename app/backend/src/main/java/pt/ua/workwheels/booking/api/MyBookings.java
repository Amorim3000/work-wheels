package pt.ua.workwheels.booking.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * WW-89 (Q-05): the caller's upcoming bookings, for the employee dashboard. Runs in the caller's
 * tenant scope and filters by the subject; the subject always comes from the session.
 */
public interface MyBookings {
    /**
     * {@code CONFIRMED} bookings that start in the future (PO Q-05, 19 Dec), soonest first, at most
     * {@code limit}.
     */
    List<Upcoming> upcoming(String subject, int limit);

    record Upcoming(UUID id, UUID hubId, String vehicleType, Instant start, Instant end) {}
}
