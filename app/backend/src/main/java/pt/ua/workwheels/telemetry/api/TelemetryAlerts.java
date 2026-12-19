package pt.ua.workwheels.telemetry.api;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * WW-28 AC6: what the operator sees. {@code OFFLINE} is derived from the latest reading with the
 * BR5 freshness rule and clears itself when a fresh reading arrives; {@code BATTERY_DROP} and
 * {@code MOVEMENT_WITHOUT_TRIP} stay until the operator dismisses them, and are shown for the last
 * {@code window} (24 h, proposal W28-D3).
 */
public interface TelemetryAlerts {
    Current current();

    /** False when there is no open, dismissible alert with this id. */
    boolean dismiss(UUID alertId, String subject);

    record Current(Instant asOf, Duration window, List<VehicleAlert> alerts) {}

    /**
     * {@code id} is null for {@code OFFLINE}, which cannot be dismissed. {@code at} is the reading
     * that raised the alert, or the last reading of an offline vehicle.
     */
    record VehicleAlert(
            UUID id,
            UUID vehicleId,
            String vehicleIdentifier,
            String kind,
            Instant at,
            String detail,
            boolean dismissible) {}
}
