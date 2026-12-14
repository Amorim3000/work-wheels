package pt.ua.workwheels.booking.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * BR21 no-show deadline calculation. Uses {@code min(start + noShow, end)} as proposed for short
 * bookings (pending PO validation of XD-09 / WW-87 Q-01).
 */
public final class BookingDeadlines {
    private BookingDeadlines() {}

    public static Instant noShowDeadline(Instant start, Instant end, Duration noShow) {
        Instant nominal = start.plus(noShow);
        return nominal.isBefore(end) ? nominal : end;
    }
}
