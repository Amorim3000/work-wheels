package pt.ua.workwheels.telemetry.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import pt.ua.workwheels.telemetry.api.GeoPosition;

/**
 * One telemetry observation, independent of how it arrived. {@code vehicleIdentifier} is the fleet
 * business identifier; {@code observedAt} is the device clock, truncated to microseconds
 * (PostgreSQL precision) so that duplicates compare equal after a database round trip.
 */
public record VehicleObservation(
        String vehicleIdentifier,
        Instant observedAt,
        int batteryPercent,
        String hubId,
        boolean locked,
        List<String> faultCodes,
        GeoPosition position) {
    public static final int MAX_TEXT_LENGTH = 64;
    public static final int MAX_FAULT_CODES = 16;

    public VehicleObservation {
        vehicleIdentifier = text(vehicleIdentifier, "vehicle_id");
        hubId = text(hubId, "hub_id");
        if (observedAt == null) throw new InvalidObservationException("observed_at is required");
        observedAt = observedAt.truncatedTo(ChronoUnit.MICROS);
        if (batteryPercent < 0 || batteryPercent > 100) {
            throw new InvalidObservationException("battery_percent must be between 0 and 100");
        }
        if (faultCodes == null || faultCodes.size() > MAX_FAULT_CODES) {
            throw new InvalidObservationException(
                    "fault_codes must have at most " + MAX_FAULT_CODES + " entries");
        }
        faultCodes = faultCodes.stream().map(code -> text(code, "fault_codes entry")).toList();
    }

    /** A reading without a GPS fix ({@code position} is optional in contract v1). */
    public VehicleObservation(
            String vehicleIdentifier,
            Instant observedAt,
            int batteryPercent,
            String hubId,
            boolean locked,
            List<String> faultCodes) {
        this(vehicleIdentifier, observedAt, batteryPercent, hubId, locked, faultCodes, null);
    }

    public Optional<GeoPosition> gpsPosition() {
        return Optional.ofNullable(position);
    }

    public boolean hasFaults() {
        return !faultCodes.isEmpty();
    }

    private static String text(String value, String field) {
        if (value == null || value.isBlank() || value.length() > MAX_TEXT_LENGTH) {
            throw new InvalidObservationException(
                    field + " must be 1.." + MAX_TEXT_LENGTH + " characters");
        }
        return value;
    }
}
