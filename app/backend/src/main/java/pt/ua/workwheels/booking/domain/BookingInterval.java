package pt.ua.workwheels.booking.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Half-open instant interval {@code [start, end)} truncated to PostgreSQL {@code timestamptz}
 * microsecond precision.
 */
public record BookingInterval(Instant start, Instant end) {
    public BookingInterval {
        if (start == null || end == null) {
            throw new IllegalArgumentException("Interval bounds must not be null");
        }
        start = start.truncatedTo(ChronoUnit.MICROS);
        end = end.truncatedTo(ChronoUnit.MICROS);
        if (!end.isAfter(start)) {
            throw new IllegalArgumentException("Interval end must be strictly after start");
        }
    }

    public static BookingInterval of(Instant start, Instant end) {
        return new BookingInterval(start, end);
    }

    public boolean overlaps(BookingInterval other) {
        return start.isBefore(other.end) && other.start.isBefore(end);
    }
}
