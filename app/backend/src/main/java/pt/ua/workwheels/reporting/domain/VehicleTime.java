package pt.ua.workwheels.reporting.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * Seconds of one vehicle inside {@code [from, to)} while it was the organization's and active (ADR
 * 0013: inactive time is excluded), split by state; and its trip starts in that time.
 *
 * <p>Time before the vehicle's first known entry is unknown and never counted (WW-91 C3, FR-008).
 */
public record VehicleTime(
        long activeSeconds, long inUseSeconds, long availableSeconds, int tripStarts) {

    /**
     * @param before the last entry strictly before {@code from}, or null when none is known
     * @param inside the entries with {@code from <= at < to}, any order
     */
    public static VehicleTime of(
            StateChange before,
            List<StateChange> inside,
            Instant from,
            Instant to,
            AvailabilityRule rule) {
        List<StateChange> changes =
                inside.stream().sorted(Comparator.comparingLong(StateChange::version)).toList();
        long active = 0;
        long inUse = 0;
        long available = 0;
        int starts = 0;
        StateChange current = before;
        Instant since = from;
        for (StateChange change : changes) {
            if (change.at().isBefore(from) || !change.at().isBefore(to)) {
                throw new IllegalArgumentException("An entry is outside the period");
            }
            if (counted(current)) {
                long seconds = Duration.between(since, change.at()).toSeconds();
                active += seconds;
                if ("IN_USE".equals(current.toState())) inUse += seconds;
                if (rule.counts(current.toState())) available += seconds;
            }
            if (change.mine()
                    && "IN_USE".equals(change.toState())
                    && !"IN_USE".equals(change.fromState())) {
                starts++;
            }
            current = change;
            since = change.at();
        }
        if (counted(current)) {
            long seconds = Duration.between(since, to).toSeconds();
            active += seconds;
            if ("IN_USE".equals(current.toState())) inUse += seconds;
            if (rule.counts(current.toState())) available += seconds;
        }
        return new VehicleTime(active, inUse, available, starts);
    }

    private static boolean counted(StateChange state) {
        return state != null && state.mine() && state.active();
    }
}
