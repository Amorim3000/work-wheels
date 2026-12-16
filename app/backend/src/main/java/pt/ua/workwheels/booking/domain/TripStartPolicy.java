package pt.ua.workwheels.booking.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import pt.ua.workwheels.telemetry.api.FreshnessPolicy;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;

/** Start-window rules for admitting a request and resolving an in-flight start against no-show. */
public final class TripStartPolicy {
    private static final Duration IN_FLIGHT_GRACE = Duration.ofSeconds(45);

    private TripStartPolicy() {}

    /** Unknown or stale telemetry fails closed; the configured minimum is inclusive. */
    public static boolean usableBattery(
            LatestTelemetry reading, int minimumPercent, FreshnessPolicy freshness, Instant now) {
        Objects.requireNonNull(freshness);
        Objects.requireNonNull(now);
        return reading != null
                && reading.batteryPercent() >= minimumPercent
                && !freshness.assess(reading, now).stale();
    }

    /** The booking start instant is inclusive and its stored no-show deadline is exclusive. */
    public static boolean mayRequest(Instant startAt, Instant noShowDeadline, Instant now) {
        Objects.requireNonNull(startAt);
        Objects.requireNonNull(noShowDeadline);
        Objects.requireNonNull(now);
        return !now.isBefore(startAt) && now.isBefore(noShowDeadline);
    }

    /** A request admitted before the deadline can finish through the exact 45-second boundary. */
    public static boolean mayActivate(Instant requestedAt, Instant noShowDeadline, Instant now) {
        Objects.requireNonNull(requestedAt);
        Objects.requireNonNull(noShowDeadline);
        Objects.requireNonNull(now);
        return requestedAt.isBefore(noShowDeadline)
                && !now.isBefore(requestedAt)
                && !now.isAfter(noShowDeadline.plus(IN_FLIGHT_GRACE));
    }

    /** The no-show sweep waits for an admitted in-flight start through its grace boundary. */
    public static boolean shouldReleaseNoShow(
            Instant noShowDeadline, Instant startRequestedAt, Instant now) {
        Objects.requireNonNull(noShowDeadline);
        Objects.requireNonNull(now);
        if (now.isBefore(noShowDeadline)) return false;
        return startRequestedAt == null
                || !startRequestedAt.isBefore(noShowDeadline)
                || now.isAfter(noShowDeadline.plus(IN_FLIGHT_GRACE));
    }
}
