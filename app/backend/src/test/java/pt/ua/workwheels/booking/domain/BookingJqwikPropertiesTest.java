package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

class BookingJqwikPropertiesTest {
    @Property(tries = 500)
    void overlapIsSymmetric(
            @ForAll @IntRange(min = -100_000, max = 100_000) int leftStart,
            @ForAll @IntRange(min = 1, max = 3_600) int leftDuration,
            @ForAll @IntRange(min = -100_000, max = 100_000) int rightStart,
            @ForAll @IntRange(min = 1, max = 3_600) int rightDuration) {
        BookingInterval left = interval(leftStart, leftDuration);
        BookingInterval right = interval(rightStart, rightDuration);

        assertThat(left.overlaps(right)).isEqualTo(right.overlaps(left));
    }

    @Property(tries = 500)
    void shiftingBothIntervalsByTheSameAmountPreservesOverlap(
            @ForAll @IntRange(min = -100_000, max = 100_000) int leftStart,
            @ForAll @IntRange(min = 1, max = 3_600) int leftDuration,
            @ForAll @IntRange(min = -100_000, max = 100_000) int rightStart,
            @ForAll @IntRange(min = 1, max = 3_600) int rightDuration,
            @ForAll @IntRange(min = -100_000, max = 100_000) int shiftSeconds) {
        BookingInterval left = interval(leftStart, leftDuration);
        BookingInterval right = interval(rightStart, rightDuration);

        assertThat(shift(left, shiftSeconds).overlaps(shift(right, shiftSeconds)))
                .isEqualTo(left.overlaps(right));
    }

    @Property(tries = 500)
    void quotaPeakMatchesIndependentBoundaryEnumeration(
            @ForAll @IntRange(min = -100_000, max = 100_000) int requestStart,
            @ForAll @IntRange(min = 1, max = 3_600) int requestDuration,
            @ForAll @IntRange(min = -100_000, max = 100_000) int firstStart,
            @ForAll @IntRange(min = 1, max = 3_600) int firstDuration,
            @ForAll @IntRange(min = -100_000, max = 100_000) int secondStart,
            @ForAll @IntRange(min = 1, max = 3_600) int secondDuration,
            @ForAll @IntRange(min = -100_000, max = 100_000) int thirdStart,
            @ForAll @IntRange(min = 1, max = 3_600) int thirdDuration) {
        BookingInterval request = interval(requestStart, requestDuration);
        List<BookingInterval> existing =
                List.of(
                        interval(firstStart, firstDuration),
                        interval(secondStart, secondDuration),
                        interval(thirdStart, thirdDuration));

        assertThat(QuotaPolicy.peakSimultaneous(existing, request))
                .isEqualTo(bruteForcePeak(existing, request));
    }

    private static BookingInterval interval(int startSeconds, int durationSeconds) {
        Instant start = Instant.ofEpochSecond(startSeconds);
        return new BookingInterval(start, start.plusSeconds(durationSeconds));
    }

    private static BookingInterval shift(BookingInterval interval, int seconds) {
        return new BookingInterval(
                interval.start().plusSeconds(seconds), interval.end().plusSeconds(seconds));
    }

    private static int bruteForcePeak(List<BookingInterval> existing, BookingInterval request) {
        int peak = 0;
        List<Instant> boundaries = new ArrayList<>();
        boundaries.add(request.start());
        existing.stream()
                .map(BookingInterval::start)
                .filter(start -> start.isAfter(request.start()) && start.isBefore(request.end()))
                .forEach(boundaries::add);
        for (Instant boundary : boundaries) {
            int active =
                    (int)
                            existing.stream()
                                    .filter(interval -> !boundary.isBefore(interval.start()))
                                    .filter(interval -> boundary.isBefore(interval.end()))
                                    .count();
            peak = Math.max(peak, active);
        }
        return peak;
    }
}
