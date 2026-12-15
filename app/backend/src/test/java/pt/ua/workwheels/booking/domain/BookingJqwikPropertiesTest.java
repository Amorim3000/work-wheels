package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;

class BookingJqwikPropertiesTest {
    private record Action(boolean cancel, int start, int duration) {}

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

    @Property(tries = 500)
    void quotaAdmissionIsMonotoneInTheQuota(
            @ForAll @IntRange(min = -10_000, max = 10_000) int requestStart,
            @ForAll @IntRange(min = 1, max = 600) int requestDuration,
            @ForAll @IntRange(min = -10_000, max = 10_000) int existingStart,
            @ForAll @IntRange(min = 1, max = 600) int existingDuration,
            @ForAll @IntRange(min = 0, max = 20) int lowQuota,
            @ForAll @IntRange(min = 0, max = 20) int increase) {
        BookingInterval request = interval(requestStart, requestDuration);
        List<BookingInterval> existing = List.of(interval(existingStart, existingDuration));

        if (QuotaPolicy.admits(existing, request, lowQuota)) {
            assertThat(QuotaPolicy.admits(existing, request, lowQuota + increase)).isTrue();
        }
        if (!QuotaPolicy.admits(existing, request, lowQuota + increase)) {
            assertThat(QuotaPolicy.admits(existing, request, lowQuota)).isFalse();
        }
    }

    @Property(tries = 500)
    void halfOpenQuotaAdjacencyDoesNotCountThePreviousBooking(
            @ForAll @IntRange(min = -10_000, max = 10_000) int start,
            @ForAll @IntRange(min = 1, max = 600) int existingDuration,
            @ForAll @IntRange(min = 1, max = 600) int requestDuration) {
        BookingInterval existing = interval(start, existingDuration);
        BookingInterval adjacent = interval(start + existingDuration, requestDuration);
        BookingInterval overlapping = interval(start + existingDuration - 1, requestDuration);

        assertThat(QuotaPolicy.admits(List.of(existing), adjacent, 1)).isTrue();
        assertThat(QuotaPolicy.admits(List.of(existing), overlapping, 1)).isFalse();
    }

    @Property(tries = 500)
    void statefulBookingAndCancellationSequencePreservesQuotaInvariant(
            @ForAll("operationSequences") List<Action> actions,
            @ForAll @IntRange(min = 1, max = 5) int quota) {
        List<BookingInterval> accepted = new ArrayList<>();
        for (Action action : actions) {
            if (action.cancel() && !accepted.isEmpty()) {
                accepted.remove(Math.floorMod(action.start(), accepted.size()));
            } else {
                BookingInterval request = interval(action.start(), action.duration());
                if (QuotaPolicy.admits(accepted, request, quota)) {
                    accepted.add(request);
                }
            }
            assertThat(maximumPeak(accepted)).isLessThanOrEqualTo(quota);
        }
    }

    @Provide
    Arbitrary<List<Action>> operationSequences() {
        Arbitrary<Action> action =
                Combinators.combine(
                                net.jqwik.api.Arbitraries.of(true, false),
                                net.jqwik.api.Arbitraries.integers().between(-500, 500),
                                net.jqwik.api.Arbitraries.integers().between(1, 120))
                        .as(Action::new);
        return action.list().ofMinSize(5).ofMaxSize(40);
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

    private static int maximumPeak(List<BookingInterval> intervals) {
        int peak = 0;
        for (BookingInterval boundary : intervals) {
            peak = Math.max(peak, bruteForcePeak(intervals, boundary));
        }
        return peak;
    }
}
