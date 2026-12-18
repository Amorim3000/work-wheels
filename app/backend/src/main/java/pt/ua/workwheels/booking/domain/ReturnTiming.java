package pt.ua.workwheels.booking.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** Pure timing rules for the trip return reminders (BR13, BR24). */
public final class ReturnTiming {
    public static final Duration FULL_HUB_EXTENSION = Duration.ofMinutes(15);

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
}
