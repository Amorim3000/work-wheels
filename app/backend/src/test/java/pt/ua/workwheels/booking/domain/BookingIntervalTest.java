package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class BookingIntervalTest {
    @Test
    void halfOpenIntervalsAdjacentDoNotOverlapWhileOneSecondEarlierOverlaps() {
        Instant t10 = Instant.parse("2026-12-15T10:00:00Z");
        Instant t11 = Instant.parse("2026-12-15T11:00:00Z");
        Instant t1110 = Instant.parse("2026-12-15T11:10:00Z");
        Instant t1109 = Instant.parse("2026-12-15T11:09:00Z");
        Instant t12 = Instant.parse("2026-12-15T12:00:00Z");

        BookingInterval first = BookingInterval.of(t10, t1110);
        assertThat(first.overlaps(BookingInterval.of(t1110, t12))).isFalse();
        assertThat(first.overlaps(BookingInterval.of(t1109, t12))).isTrue();
        assertThat(first.overlaps(BookingInterval.of(t10, t11))).isTrue();
    }

    @Test
    void truncatesToMicrosecondsAndRejectsInvertedOrEmpty() {
        Instant s = Instant.parse("2026-12-15T10:00:00.123456789Z");
        Instant e = Instant.parse("2026-12-15T11:00:00.123456789Z");
        BookingInterval interval = BookingInterval.of(s, e);
        assertThat(interval.start()).isEqualTo(Instant.parse("2026-12-15T10:00:00.123456Z"));
        assertThat(interval.end()).isEqualTo(Instant.parse("2026-12-15T11:00:00.123456Z"));

        assertThatThrownBy(() -> BookingInterval.of(s, s))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BookingInterval.of(e, s))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
