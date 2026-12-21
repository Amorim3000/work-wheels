package pt.ua.workwheels.billing.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * WW-118 FR-001: the overtime amount of one trip. Pure: no clock, no framework.
 *
 * <ul>
 *   <li>Overdue threshold {@code T = E + (F − 1) × D}; a full-hub extension never moves it (D-06).
 *   <li>Grace {@code G} = the normal grace, plus the full-hub extension once per trip when it was
 *       granted before {@code T} (P-2b, R-2, PO Q-01: the instant, not a boolean).
 *   <li>Charge end {@code C} = the earliest of the actual end, {@code T} (the cap, R-2) and the
 *       fault-stop instant {@code S} when it exists (R-4).
 *   <li>Blocks = started blocks after {@code E + G}: {@code ceil(max(0, C − (E + G)) / block)}, at
 *       {@code Instant} precision (PO Q-02: one millisecond past the grace is one block).
 *   <li>A booked duration at most the grace can be overdue with no overtime (PO Q-11: no minimum
 *       cap).
 * </ul>
 */
public final class OvertimePolicy {
    private final Rules rules;

    public OvertimePolicy(Rules rules) {
        this.rules = Objects.requireNonNull(rules);
    }

    /** The parameters of BR13 and BR25; the defaults live in {@code RuleDefaults}. */
    public record Rules(
            Duration grace,
            Duration fullHubExtension,
            Duration block,
            long centsPerBlock,
            int overdueFactor) {
        public Rules {
            Objects.requireNonNull(grace);
            Objects.requireNonNull(fullHubExtension);
            Objects.requireNonNull(block);
            if (grace.isNegative() || fullHubExtension.isNegative())
                throw new IllegalArgumentException("grace and extension must not be negative");
            if (block.isZero() || block.isNegative())
                throw new IllegalArgumentException("block must be positive");
            if (centsPerBlock <= 0) throw new IllegalArgumentException("rate must be positive");
            if (overdueFactor < 2)
                throw new IllegalArgumentException("overdue factor must be >= 2");
        }
    }

    /**
     * The facts one calculation needs; {@code fullHubExtensionAt} and {@code stoppedAt} may be
     * null.
     */
    public record Facts(
            Instant plannedEnd,
            Duration bookedDuration,
            Instant end,
            Instant fullHubExtensionAt,
            Instant stoppedAt) {
        public Facts {
            Objects.requireNonNull(plannedEnd);
            Objects.requireNonNull(bookedDuration);
            Objects.requireNonNull(end);
            if (bookedDuration.isNegative())
                throw new IllegalArgumentException("booked duration must not be negative");
        }
    }

    public Instant overdueThreshold(Instant plannedEnd, Duration bookedDuration) {
        return plannedEnd.plus(bookedDuration.multipliedBy(rules.overdueFactor() - 1L));
    }

    public Instant chargeEnd(Facts f) {
        Instant c = f.end();
        Instant t = overdueThreshold(f.plannedEnd(), f.bookedDuration());
        if (t.isBefore(c)) c = t;
        if (f.stoppedAt() != null && f.stoppedAt().isBefore(c)) c = f.stoppedAt();
        return c;
    }

    public Duration grace(Facts f) {
        Instant t = overdueThreshold(f.plannedEnd(), f.bookedDuration());
        boolean extended = f.fullHubExtensionAt() != null && f.fullHubExtensionAt().isBefore(t);
        return extended ? rules.grace().plus(rules.fullHubExtension()) : rules.grace();
    }

    public long blocks(Facts f) {
        Instant graceEnd = f.plannedEnd().plus(grace(f));
        Duration late = Duration.between(graceEnd, chargeEnd(f));
        if (late.isNegative() || late.isZero()) return 0;
        long nanos = late.toNanos();
        long block = rules.block().toNanos();
        return (nanos + block - 1) / block;
    }

    public long amountCents(Facts f) {
        return Math.multiplyExact(blocks(f), rules.centsPerBlock());
    }
}
