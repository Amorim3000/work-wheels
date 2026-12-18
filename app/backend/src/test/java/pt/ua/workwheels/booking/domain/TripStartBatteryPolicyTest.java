package pt.ua.workwheels.booking.domain;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.telemetry.api.FreshnessPolicy;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;

class TripStartBatteryPolicyTest {
    private final Instant now = Instant.parse("2026-12-16T10:00:00Z");
    private final FreshnessPolicy freshness = new FreshnessPolicy(Duration.ofMinutes(5));

    @Test
    void acceptsExactlyTwentyPercentWhenFresh() {
        assertTrue(TripStartPolicy.usableBattery(reading(20, now), 20, freshness, now));
    }

    @Test
    void rejectsLowUnknownAndStaleBattery() {
        assertFalse(TripStartPolicy.usableBattery(reading(19, now), 20, freshness, now));
        assertFalse(TripStartPolicy.usableBattery(null, 20, freshness, now));
        assertFalse(
                TripStartPolicy.usableBattery(
                        reading(90, now.minus(Duration.ofMinutes(5)).minusMillis(1)),
                        20,
                        freshness,
                        now));
    }

    private LatestTelemetry reading(int battery, Instant at) {
        return new LatestTelemetry(
                UUID.randomUUID(), battery, battery < 20, null, false, List.of(), at, at);
    }
}
