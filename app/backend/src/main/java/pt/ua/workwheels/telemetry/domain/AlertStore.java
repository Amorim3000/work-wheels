package pt.ua.workwheels.telemetry.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Outbound port for WW-28 AC6 alerts. */
public interface AlertStore {
    /** Idempotent per (vehicle, kind, reading): a redelivered reading raises nothing new. */
    void raise(UUID vehicleId, AlertKind kind, Instant observedAt, String detail, Instant raisedAt);

    /** Alerts raised at or after {@code since} and not dismissed, newest first. */
    List<StoredAlert> openSince(Instant since);

    /** The latest reading of each active, not retired vehicle that has one. */
    List<LastReading> lastReadings();

    /** True when an open alert with this id was dismissed now. */
    boolean dismiss(UUID alertId, String subject, Instant at);

    record StoredAlert(
            UUID id,
            UUID vehicleId,
            String vehicleIdentifier,
            AlertKind kind,
            Instant observedAt,
            String detail,
            Instant raisedAt) {}

    record LastReading(
            UUID vehicleId, String vehicleIdentifier, Instant observedAt, Instant receivedAt) {}

    AlertStore NONE =
            new AlertStore() {
                @Override
                public void raise(
                        UUID vehicleId,
                        AlertKind kind,
                        Instant observedAt,
                        String detail,
                        Instant raisedAt) {}

                @Override
                public List<StoredAlert> openSince(Instant since) {
                    return List.of();
                }

                @Override
                public List<LastReading> lastReadings() {
                    return List.of();
                }

                @Override
                public boolean dismiss(UUID alertId, String subject, Instant at) {
                    return false;
                }
            };
}
