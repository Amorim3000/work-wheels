package pt.ua.workwheels.maintenance.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * BR16: the time a ticket may stay unresolved, by priority. The hours are a client contract term,
 * so they are configured, with the approved defaults (P1 4 h, P2 24 h, P3 72 h).
 */
public record SlaPolicy(Duration p1, Duration p2, Duration p3) {
    public SlaPolicy {
        for (Duration d : new Duration[] {p1, p2, p3}) {
            if (d == null || d.isZero() || d.isNegative()) {
                throw new IllegalArgumentException("An SLA duration must be positive");
            }
        }
    }

    public static SlaPolicy defaults() {
        return new SlaPolicy(Duration.ofHours(4), Duration.ofHours(24), Duration.ofHours(72));
    }

    public Instant deadline(Priority priority, Instant createdAt) {
        return createdAt.plus(window(priority));
    }

    /** The SLA window of a priority. */
    public Duration window(Priority priority) {
        return switch (priority) {
            case P1 -> p1;
            case P2 -> p2;
            case P3 -> p3;
        };
    }

    /**
     * Decision D1, the only place the rule lives: a ticket is near its deadline when the time left
     * is at most {@code fraction} of its SLA window (creation to deadline). An overdue ticket is
     * near too. {@code fraction} must be between 0 and 1.
     */
    public static boolean isNearDeadline(
            Instant createdAt, Instant deadline, Instant now, double fraction) {
        requireValidFraction(fraction);
        Duration window = Duration.between(createdAt, deadline);
        Duration threshold = Duration.ofNanos((long) (window.toNanos() * fraction));
        return Duration.between(now, deadline).compareTo(threshold) <= 0;
    }

    /** Lets a bad configuration value stop the application at startup instead of every list. */
    public static void requireValidFraction(double fraction) {
        if (!(fraction >= 0.0 && fraction <= 1.0)) {
            throw new IllegalArgumentException(
                    "The near-deadline fraction must be between 0 and 1");
        }
    }
}
