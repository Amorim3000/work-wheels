package pt.ua.workwheels.telemetry.api;

import java.time.Duration;
import java.time.Instant;

/**
 * BR5, the one staleness rule for every module (WW-117 FR-016). A reading is judged by the worse of
 * two clocks: the device's {@code observedAt} (a buffered message is old even if it arrived just
 * now) and the server's {@code receivedAt} (a fast device clock cannot make an old reading look
 * fresh). Older than the limit is stale; equal to it is still fresh. A stale reading is unknown for
 * operational decisions; its last value and the age stay available for diagnosis, so this answers
 * about the reading and never hides it.
 */
public final class FreshnessPolicy {
    private final Duration limit;

    public FreshnessPolicy(Duration limit) {
        if (limit == null || limit.isZero() || limit.isNegative()) {
            throw new IllegalArgumentException("The staleness limit must be positive");
        }
        this.limit = limit;
    }

    /** The age is never negative, whatever a device clock says. */
    public Freshness assess(Instant observedAt, Instant receivedAt, Instant now) {
        Duration byDevice = Duration.between(observedAt, now);
        Duration byServer = Duration.between(receivedAt, now);
        Duration age = byDevice.compareTo(byServer) >= 0 ? byDevice : byServer;
        if (age.isNegative()) {
            age = Duration.ZERO;
        }
        return new Freshness(age, age.compareTo(limit) > 0);
    }

    public Freshness assess(LatestTelemetry latest, Instant now) {
        return assess(latest.observedAt(), latest.receivedAt(), now);
    }

    public record Freshness(Duration age, boolean stale) {}
}
