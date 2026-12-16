package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.LongRange;

class BookingJqwikPropertiesTest {
    private record Action(boolean cancel, int start, int duration) {}

    @Property(tries = 1_000)
    void overlapIsSymmetric(
            @ForAll @IntRange(min = -100_000, max = 100_000) int leftStart,
            @ForAll @IntRange(min = 1, max = 3_600) int leftDuration,
            @ForAll @IntRange(min = -100_000, max = 100_000) int rightStart,
            @ForAll @IntRange(min = 1, max = 3_600) int rightDuration) {
        BookingInterval left = interval(leftStart, leftDuration);
        BookingInterval right = interval(rightStart, rightDuration);

        assertThat(left.overlaps(right)).isEqualTo(right.overlaps(left));
    }

    @Property(tries = 1_000)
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

    @Property(tries = 1_000)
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

    @Property(tries = 1_000)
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

    @Property(tries = 1_000)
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

    @Property(tries = 1_000)
    void turnaroundBoundaryIsSymmetricAroundTheBlockedInterval(
            @ForAll @IntRange(min = -10_000, max = 10_000) int start,
            @ForAll @IntRange(min = 1, max = 600) int duration,
            @ForAll @IntRange(min = 0, max = 1_200) int buffer,
            @ForAll @IntRange(min = 1, max = 120) int requestDuration) {
        Instant existingStart = Instant.ofEpochSecond(start);
        Instant existingEnd = existingStart.plusSeconds(duration);
        Instant blockedEnd = existingEnd.plusSeconds(buffer);
        BookingInterval prior = new BookingInterval(existingStart, blockedEnd);
        BookingInterval adjacentAfter =
                new BookingInterval(blockedEnd, blockedEnd.plusSeconds(requestDuration));
        BookingInterval oneSecondInsideAfter =
                new BookingInterval(
                        blockedEnd.minusSeconds(1),
                        blockedEnd.minusSeconds(1).plusSeconds(requestDuration));
        Instant nextBlockedStart = existingStart.minusSeconds(buffer);
        BookingInterval next = new BookingInterval(nextBlockedStart, existingEnd);
        BookingInterval adjacentBefore =
                new BookingInterval(
                        nextBlockedStart.minusSeconds(requestDuration), nextBlockedStart);
        BookingInterval oneSecondInsideBefore =
                new BookingInterval(
                        nextBlockedStart.minusSeconds(requestDuration).plusSeconds(1),
                        nextBlockedStart.plusSeconds(1));

        assertThat(prior.overlaps(adjacentAfter)).isFalse();
        assertThat(prior.overlaps(oneSecondInsideAfter)).isTrue();
        assertThat(adjacentBefore.overlaps(next)).isFalse();
        assertThat(oneSecondInsideBefore.overlaps(next)).isTrue();
    }

    @Property(tries = 1_000)
    void organizationMaximumDurationHasAnExactInclusiveBoundary(
            @ForAll @IntRange(min = 1, max = 240) int maximum,
            @ForAll @IntRange(min = 1, max = 240) int lower) {
        Instant now = Instant.parse("2027-01-15T12:00:00Z");
        BookingRequestPolicy.Request atMaximum = requestAt(now, maximum);
        BookingRequestPolicy.Request belowMaximum = requestAt(now, Math.min(lower, maximum));
        BookingRequestPolicy.Request aboveMaximum = requestAt(now, maximum + 1);

        BookingRequestPolicy.validate(atMaximum, java.time.Duration.ofMinutes(maximum), now);
        BookingRequestPolicy.validate(belowMaximum, java.time.Duration.ofMinutes(maximum), now);
        assertThatThrownBy(() ->
                        BookingRequestPolicy.validate(
                                aboveMaximum, java.time.Duration.ofMinutes(maximum), now))
                .isInstanceOf(BookingRequestPolicy.ValidationException.class)
                .extracting(error -> ((BookingRequestPolicy.ValidationException) error).code())
                .isEqualTo("MAX_DURATION");
    }

    @Property(tries = 1_000)
    void horizonAcceptsExactLimitAndRejectsOneSecondBeyond(
            @ForAll @LongRange(min = 1_700_000_000L, max = 1_800_000_000L) long epochSecond,
            @ForAll @IntRange(min = 0, max = 86_399) int secondOfDay) {
        Instant now = Instant.ofEpochSecond(epochSecond + secondOfDay);
        Instant limit = now.plusSeconds(30L * 24 * 60 * 60);
        BookingRequestPolicy.Request atLimit = requestAt(limit, 60);
        BookingRequestPolicy.Request beyond = requestAt(limit.plusSeconds(1), 60);

        BookingRequestPolicy.validateHorizon(atLimit, now);
        assertThatThrownBy(() -> BookingRequestPolicy.validateHorizon(beyond, now))
                .isInstanceOf(BookingRequestPolicy.ValidationException.class)
                .extracting(error -> ((BookingRequestPolicy.ValidationException) error).code())
                .isEqualTo("VALIDATION_FAILED");
    }

    @Property(tries = 1_000)
    void equivalentOffsetSpellingsParseToTheSameInstant(
            @ForAll @LongRange(min = 1_700_000_000L, max = 1_800_000_000L) long epochSecond,
            @ForAll @IntRange(min = -720, max = 840) int offsetMinutes) {
        Instant instant = Instant.ofEpochSecond(epochSecond);
        java.time.ZoneOffset offset = java.time.ZoneOffset.ofTotalSeconds(offsetMinutes * 60);
        String offsetText = java.time.OffsetDateTime.ofInstant(instant, offset).toString();

        BookingRequestPolicy.Request utc = requestAt(instant, 60);
        BookingRequestPolicy.Request withOffset = BookingRequestPolicy.parse(offsetText, 60);

        assertThat(withOffset.explicitStart()).isEqualTo(utc.explicitStart());
        assertThat(withOffset.duration()).isEqualTo(utc.duration());
    }

    @Property(tries = 1_000)
    void quotaAdmissionIsDownwardClosedWhenRequestWindowShrinks(
            @ForAll @IntRange(min = -10_000, max = 10_000) int requestStart,
            @ForAll @IntRange(min = 2, max = 600) int requestDuration,
            @ForAll @IntRange(min = 0, max = 600) int leftTrim,
            @ForAll @IntRange(min = 0, max = 600) int rightTrim,
            @ForAll @IntRange(min = 1, max = 6) int quota) {
        int boundedLeft = Math.min(leftTrim, requestDuration - 1);
        int boundedRight = Math.min(rightTrim, requestDuration - boundedLeft - 1);
        BookingInterval whole = interval(requestStart, requestDuration);
        BookingInterval smaller =
                interval(requestStart + boundedLeft, requestDuration - boundedLeft - boundedRight);
        List<BookingInterval> existing =
                List.of(
                        interval(requestStart - 120, 60),
                        interval(requestStart + 30, 45),
                        interval(requestStart + requestDuration, 60));

        if (QuotaPolicy.admits(existing, whole, quota)) {
            assertThat(QuotaPolicy.admits(existing, smaller, quota)).isTrue();
        }
    }

    @Property(tries = 1_000)
    void selectedVehicleMatchesIndependentGlobalPriorityOracleAndIgnoresInputOrder(
            @ForAll("candidateSets") List<VehicleSelector.Candidate> candidates) {
        VehicleSelector.Candidate selected = VehicleSelector.rank(candidates).getFirst();
        VehicleSelector.Candidate expected = referenceWinner(candidates);

        assertThat(selected).isEqualTo(expected);
        assertThat(VehicleSelector.rank(reversed(candidates)).getFirst()).isEqualTo(expected);
        assertThat(VehicleSelector.rank(sortedById(candidates)).getFirst()).isEqualTo(expected);
    }

    @Property(tries = 1_000)
    void cancellingOneExistingBookingPreservesFeasibilityOfAnAdmittedRequest(
            @ForAll @IntRange(min = -10_000, max = 10_000) int requestStart,
            @ForAll @IntRange(min = 1, max = 600) int requestDuration,
            @ForAll @IntRange(min = -10_000, max = 10_000) int firstStart,
            @ForAll @IntRange(min = 1, max = 600) int firstDuration,
            @ForAll @IntRange(min = -10_000, max = 10_000) int secondStart,
            @ForAll @IntRange(min = 1, max = 600) int secondDuration,
            @ForAll @IntRange(min = -10_000, max = 10_000) int thirdStart,
            @ForAll @IntRange(min = 1, max = 600) int thirdDuration,
            @ForAll @IntRange(min = 0, max = 2) int cancelledIndex,
            @ForAll @IntRange(min = 1, max = 6) int quota) {
        BookingInterval request = interval(requestStart, requestDuration);
        List<BookingInterval> existing =
                new ArrayList<>(
                        List.of(
                                interval(firstStart, firstDuration),
                                interval(secondStart, secondDuration),
                                interval(thirdStart, thirdDuration)));

        if (QuotaPolicy.admits(existing, request, quota)) {
            existing.remove(cancelledIndex);
            assertThat(QuotaPolicy.admits(existing, request, quota)).isTrue();
        }
    }

    @Property(tries = 1_000)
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

    @Provide
    Arbitrary<List<VehicleSelector.Candidate>> candidateSets() {
        return net.jqwik.api.Arbitraries.integers()
                .between(-10_000, 10_000)
                .list()
                .ofMinSize(1)
                .ofMaxSize(20)
                .map(values -> {
                    List<VehicleSelector.Candidate> candidates = new ArrayList<>();
                    for (int index = 0; index < values.size(); index++) {
                        int value = values.get(index);
                        boolean unlimitedSlack = Math.floorMod(value, 17) == 0;
                        boolean batteryUnknown = Math.floorMod(value, 7) == 0;
                        candidates.add(
                                new VehicleSelector.Candidate(
                                        new java.util.UUID(0, index),
                                        "vehicle-" + index,
                                        unlimitedSlack
                                                ? null
                                                : Duration.ofMinutes(Math.floorMod(value, 62)),
                                        batteryUnknown ? null : Math.floorMod(value, 101),
                                        batteryUnknown));
                    }
                    return candidates;
                });
    }

    private static BookingInterval interval(int startSeconds, int durationSeconds) {
        Instant start = Instant.ofEpochSecond(startSeconds);
        return new BookingInterval(start, start.plusSeconds(durationSeconds));
    }

    private static BookingRequestPolicy.Request requestAt(Instant instant, int durationMinutes) {
        return BookingRequestPolicy.parse(instant.toString(), durationMinutes);
    }

    private static VehicleSelector.Candidate referenceWinner(
            List<VehicleSelector.Candidate> candidates) {
        VehicleSelector.Candidate winner = candidates.getFirst();
        for (int index = 1; index < candidates.size(); index++) {
            VehicleSelector.Candidate candidate = candidates.get(index);
            if (referencePrefers(candidate, winner)) {
                winner = candidate;
            }
        }
        return winner;
    }

    private static boolean referencePrefers(
            VehicleSelector.Candidate candidate, VehicleSelector.Candidate current) {
        boolean candidateShort = isShortGap(candidate);
        boolean currentShort = isShortGap(current);
        if (candidateShort != currentShort) {
            return !candidateShort;
        }
        int batteryOrder = compareBattery(candidate, current);
        int gapOrder = compareGap(candidate, current);
        int order = candidateShort ? gapOrder : batteryOrder;
        if (order == 0) order = candidateShort ? batteryOrder : gapOrder;
        if (order == 0) {
            order = candidate.identifier().compareTo(current.identifier());
        }
        if (order == 0) {
            order = candidate.id().compareTo(current.id());
        }
        return order < 0;
    }

    private static boolean isShortGap(VehicleSelector.Candidate candidate) {
        Duration gap = candidate.gapFromPreviousBooking();
        return gap != null && gap.compareTo(Duration.ofMinutes(60)) < 0;
    }

    private static int compareBattery(
            VehicleSelector.Candidate left, VehicleSelector.Candidate right) {
        if (left.batteryUnknown() != right.batteryUnknown()) {
            return left.batteryUnknown() ? 1 : -1;
        }
        if (left.batteryUnknown()) {
            return 0;
        }
        return Integer.compare(right.batteryPercent(), left.batteryPercent());
    }

    private static int compareGap(VehicleSelector.Candidate left, VehicleSelector.Candidate right) {
        if (left.gapFromPreviousBooking() == null || right.gapFromPreviousBooking() == null) {
            if (left.gapFromPreviousBooking() == null && right.gapFromPreviousBooking() == null) {
                return 0;
            }
            return left.gapFromPreviousBooking() == null ? -1 : 1;
        }
        return right.gapFromPreviousBooking().compareTo(left.gapFromPreviousBooking());
    }

    private static List<VehicleSelector.Candidate> reversed(
            List<VehicleSelector.Candidate> candidates) {
        List<VehicleSelector.Candidate> reversed = new ArrayList<>(candidates);
        java.util.Collections.reverse(reversed);
        return reversed;
    }

    private static List<VehicleSelector.Candidate> sortedById(
            List<VehicleSelector.Candidate> candidates) {
        return candidates.stream()
                .sorted(java.util.Comparator.comparing(VehicleSelector.Candidate::id))
                .toList();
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
