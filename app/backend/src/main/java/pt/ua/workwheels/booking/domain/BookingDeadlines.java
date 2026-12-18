package pt.ua.workwheels.booking.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * BR21 no-show deadline calculation using the PO-approved XD-09 rule: {@code min(start + noShow,
 * end)}.
 */
public final class BookingDeadlines {
    private BookingDeadlines() {}

    public static Instant noShowDeadline(Instant start, Instant end, Duration noShow) {
        Instant nominal = start.plus(noShow);
        return nominal.isBefore(end) ? nominal : end;
    }
}
