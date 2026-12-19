package pt.ua.workwheels.booking.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Pure timing rules for the trip return reminders (BR13, BR24). */
public final class ReturnTiming {
    public static final Duration FULL_HUB_EXTENSION = Duration.ofMinutes(15);

    /** BR13, PO decision Q88-9 (2026-12-17): repeat the overtime reminder every 15 minutes. */
    public static final Duration OVERTIME_REMINDER_INTERVAL = Duration.ofMinutes(15);

    private ReturnTiming() {}

    public static boolean endApproaching(Instant now, Instant plannedEnd, long bookedMinutes) {
        Objects.requireNonNull(now);
        Objects.requireNonNull(plannedEnd);
        return bookedMinutes > 15
                && !now.isBefore(plannedEnd.minus(Duration.ofMinutes(5)))
                && now.isBefore(plannedEnd);
    }

    public static Instant returnBy(
            Instant plannedEnd, long graceMinutes, boolean extensionGranted) {
        Objects.requireNonNull(plannedEnd);
        return plannedEnd
                .plus(Duration.ofMinutes(graceMinutes))
                .plus(extensionGranted ? FULL_HUB_EXTENSION : Duration.ZERO);
    }

    public static boolean overtimeRunning(Instant now, Instant returnBy) {
        return returnBy != null && now.isAfter(returnBy);
    }

    /**
     * The instant of the overtime reminder in force at {@code now}: the first one when overtime
     * starts (at {@code returnBy}), then one every {@link #OVERTIME_REMINDER_INTERVAL}. Empty while
     * overtime is not running. Each instant identifies one reminder, so a client shows it once
     * however often it re-reads the trip.
     */
    public static Optional<Instant> currentOvertimeReminder(Instant now, Instant returnBy) {
        Objects.requireNonNull(now);
        if (!overtimeRunning(now, returnBy)) return Optional.empty();
        long elapsed = Duration.between(returnBy, now).toNanos();
        long interval = OVERTIME_REMINDER_INTERVAL.toNanos();
        return Optional.of(returnBy.plusNanos(elapsed / interval * interval));
    }
}
