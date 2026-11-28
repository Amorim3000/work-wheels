package pt.ua.workwheels.telemetry.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Last accepted telemetry of one vehicle. {@code lowBattery} is derived from the configured
 * threshold.
 */
public record LatestTelemetry(
        UUID vehicleId,
        int batteryPercent,
        boolean lowBattery,
        String hubId,
        boolean locked,
        List<String> faultCodes,
        Instant observedAt,
        Instant receivedAt) {}
