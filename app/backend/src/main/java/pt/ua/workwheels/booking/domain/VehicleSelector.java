package pt.ua.workwheels.booking.domain;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * BR20 deterministic vehicle ranking: largest slack after previous active booking (none =
 * unlimited), highest fresh battery (unknown/stale last), lowest ordinal {@code identifier}, then
 * lowest {@code id}.
 */
public final class VehicleSelector {
    public record Candidate(
            UUID id,
            String identifier,
            Duration slack,
            Integer batteryPercent,
            boolean batteryUnknown) {}

    private static final Comparator<Candidate> ORDER =
            Comparator.comparing((Candidate c) -> c.slack() == null ? 0 : 1)
                    .thenComparing(
                            Candidate::slack, Comparator.nullsFirst(Comparator.reverseOrder()))
                    .thenComparing(c -> c.batteryUnknown() || c.batteryPercent() == null ? 1 : 0)
                    .thenComparing(
                            Candidate::batteryPercent,
                            Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(Candidate::identifier)
                    .thenComparing(Candidate::id);

    private VehicleSelector() {}

    public static List<Candidate> rank(List<Candidate> candidates) {
        return candidates.stream().sorted(ORDER).toList();
    }
}
