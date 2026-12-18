package pt.ua.workwheels.booking.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BookingDomainPropertiesTest {
    private static final int CASES = 500;

    @Test
    void intervalOverlapIsSymmetric() {
        Random random = new Random(30);
        for (int i = 0; i < CASES; i++) {
            BookingInterval left = interval(random);
            BookingInterval right = interval(random);

            assertThat(left.overlaps(right)).isEqualTo(right.overlaps(left));
        }
    }

    @Test
    void shiftingEveryIntervalPreservesOverlap() {
        Random random = new Random(31);
        for (int i = 0; i < CASES; i++) {
            BookingInterval left = interval(random);
            BookingInterval right = interval(random);
            long shiftSeconds = random.nextLong(-100_000, 100_001);

            assertThat(shift(left, shiftSeconds).overlaps(shift(right, shiftSeconds)))
                    .isEqualTo(left.overlaps(right));
        }
    }

    @Test
    void quotaPeakMatchesIndependentBoundaryEnumeration() {
        Random random = new Random(32);
        for (int i = 0; i < CASES; i++) {
            List<BookingInterval> existing = intervals(random);
            BookingInterval request = interval(random);

            assertThat(QuotaPolicy.peakSimultaneous(existing, request))
                    .isEqualTo(bruteForcePeak(existing, request));
        }
    }

    @Test
    void raisingQuotaCannotTurnAnAdmissionIntoARefusal() {
        Random random = new Random(33);
        for (int i = 0; i < CASES; i++) {
            List<BookingInterval> existing = intervals(random);
            BookingInterval request = interval(random);
            int quota = random.nextInt(1, 13);

            if (QuotaPolicy.admits(existing, request, quota)) {
                assertThat(QuotaPolicy.admits(existing, request, quota + 1)).isTrue();
            }
        }
    }

    @Test
    void vehicleRankingDoesNotDependOnInputPermutation() {
        Random random = new Random(34);
        for (int i = 0; i < CASES; i++) {
            List<VehicleSelector.Candidate> candidates = candidates(random);
            List<UUID> ranked = rank(candidates);
            Collections.reverse(candidates);

            assertThat(rank(candidates)).containsExactlyElementsOf(ranked);
        }
    }

    private static BookingInterval interval(Random random) {
        long start = random.nextLong(-100_000, 100_001);
        long duration = random.nextLong(1, 3_601);
        return new BookingInterval(
                Instant.ofEpochSecond(start), Instant.ofEpochSecond(start + duration));
    }

    private static List<BookingInterval> intervals(Random random) {
        int size = random.nextInt(9);
        List<BookingInterval> intervals = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            intervals.add(interval(random));
        }
        return intervals;
    }

    private static List<VehicleSelector.Candidate> candidates(Random random) {
        List<Integer> values = new ArrayList<>();
        for (int value = 0; value <= 100; value++) {
            values.add(value);
        }
        Collections.shuffle(values, random);
        List<VehicleSelector.Candidate> candidates = new ArrayList<>();
        for (int value : values.subList(0, random.nextInt(1, 9))) {
            candidates.add(candidate(value));
        }
        return candidates;
    }

    private static VehicleSelector.Candidate candidate(int value) {
        return new VehicleSelector.Candidate(
                UUID.nameUUIDFromBytes(("vehicle-" + value).getBytes(StandardCharsets.UTF_8)),
                "WW-" + value,
                Duration.ofMinutes(value % 30),
                value % 100,
                false);
    }

    private static List<UUID> rank(List<VehicleSelector.Candidate> candidates) {
        return VehicleSelector.rank(candidates).stream()
                .map(VehicleSelector.Candidate::id)
                .toList();
    }

    private static BookingInterval shift(BookingInterval interval, long seconds) {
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
