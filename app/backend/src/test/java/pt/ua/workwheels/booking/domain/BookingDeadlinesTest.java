package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class BookingDeadlinesTest {
    @Test
    void noShowDeadlineCapsAtBookingEndForShortBookings() {
        Instant start = Instant.parse("2026-12-15T09:00:00Z");
        Instant shortEnd = Instant.parse("2026-12-15T09:10:00Z");
        Instant longEnd = Instant.parse("2026-12-15T10:00:00Z");
        Duration noShow = Duration.ofMinutes(15);

        assertThat(BookingDeadlines.noShowDeadline(start, shortEnd, noShow)).isEqualTo(shortEnd);
        assertThat(BookingDeadlines.noShowDeadline(start, longEnd, noShow))
                .isEqualTo(Instant.parse("2026-12-15T09:15:00Z"));
    }
}
