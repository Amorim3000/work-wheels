package pt.ua.workwheels.telemetry.api;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Last accepted telemetry of one vehicle. {@code lowBattery} is derived from the configured
 * threshold. {@code position} is {@code null} when the last reading had no GPS fix; {@code
 * positionSince} is the device time of the first consecutive reading at that position (WW-28, R-4).
 */
public record LatestTelemetry(
        UUID vehicleId,
        int batteryPercent,
        boolean lowBattery,
        String hubId,
        boolean locked,
        List<String> faultCodes,
        Instant observedAt,
        Instant receivedAt,
        GeoPosition position,
        Instant positionSince) {

    /** A reading without a GPS fix. */
    public LatestTelemetry(
            UUID vehicleId,
            int batteryPercent,
            boolean lowBattery,
            String hubId,
            boolean locked,
            List<String> faultCodes,
            Instant observedAt,
            Instant receivedAt) {
        this(
                vehicleId,
                batteryPercent,
                lowBattery,
                hubId,
                locked,
                faultCodes,
                observedAt,
                receivedAt,
                null,
                null);
    }

    /**
     * R-4: true when readings show the vehicle at one position for at least {@code minimum},
     * counted from {@code from} (for example the time the fault was reported) or from when it
     * arrived there, whichever is later. Proof comes only from readings: the time is measured up to
     * the last reading, never up to "now", so a vehicle that stopped reporting proves nothing more.
     */
    public boolean stationaryFor(Duration minimum, Instant from) {
        if (position == null || positionSince == null) return false;
        Instant start = positionSince.isAfter(from) ? positionSince : from;
        return !Duration.between(start, observedAt).minus(minimum).isNegative();
    }
}
