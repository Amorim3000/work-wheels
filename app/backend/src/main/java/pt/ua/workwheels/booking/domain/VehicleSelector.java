package pt.ua.workwheels.booking.domain;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** BR20 ranking shared by booking assignment and booking reassignment. */
public final class VehicleSelector {
    public record Candidate(
            UUID id,
            String identifier,
            Duration gapFromPreviousBooking,
            Integer batteryPercent,
            boolean batteryUnknown) {}

    private static final Duration BATTERY_PRIORITY_GAP = Duration.ofMinutes(60);
    private static final Comparator<Candidate> BATTERY_ORDER =
            Comparator.comparing(Candidate::batteryUnknown)
                    .thenComparing(
                            Candidate::batteryPercent,
                            Comparator.nullsLast(Comparator.reverseOrder()));
    private static final Comparator<Candidate> GAP_FIRST =
            Comparator.comparing(
                            Candidate::gapFromPreviousBooking,
                            Comparator.nullsFirst(Comparator.reverseOrder()))
                    .thenComparing(BATTERY_ORDER)
                    .thenComparing(Candidate::identifier)
                    .thenComparing(Candidate::id);
    private static final Comparator<Candidate> BATTERY_FIRST =
            BATTERY_ORDER
                    .thenComparing(
                            Candidate::gapFromPreviousBooking,
                            Comparator.nullsFirst(Comparator.reverseOrder()))
                    .thenComparing(Candidate::identifier)
                    .thenComparing(Candidate::id);

    private VehicleSelector() {}

    public static List<Candidate> rank(List<Candidate> candidates) {
        return candidates.stream()
                .sorted((left, right) -> {
                    boolean leftBelowThreshold = isBelowThreshold(left);
                    boolean rightBelowThreshold = isBelowThreshold(right);
                    if (leftBelowThreshold != rightBelowThreshold) {
                        return Boolean.compare(leftBelowThreshold, rightBelowThreshold);
                    }
                    return (leftBelowThreshold ? GAP_FIRST : BATTERY_FIRST).compare(left, right);
                })
                .toList();
    }

    private static boolean isBelowThreshold(Candidate candidate) {
        Duration gap = candidate.gapFromPreviousBooking();
        return gap != null && gap.compareTo(BATTERY_PRIORITY_GAP) < 0;
    }
}
