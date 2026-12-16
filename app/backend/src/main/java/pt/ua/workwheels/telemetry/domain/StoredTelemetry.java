package pt.ua.workwheels.telemetry.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * The stored latest reading. {@code positionSince} is the device time of the first consecutive
 * reading at the current position; {@code null} when the last reading had no GPS fix (WW-28, R-4).
 */
public record StoredTelemetry(
        UUID vehicleId, VehicleObservation observation, Instant receivedAt, Instant positionSince) {

    public StoredTelemetry(UUID vehicleId, VehicleObservation observation, Instant receivedAt) {
        this(vehicleId, observation, receivedAt, null);
    }
}
