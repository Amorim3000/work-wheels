package pt.ua.workwheels.telemetry.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Outbound port: latest state per vehicle. */
public interface LatestTelemetryStore {
    enum Write {
        APPLIED,
        DUPLICATE,
        STALE
    }

    /**
     * Atomically stores the observation only if it is newer (by observed_at) than the stored one.
     */
    Write upsertIfNewer(UUID vehicleId, VehicleObservation observation, Instant receivedAt);

    Optional<StoredTelemetry> find(UUID vehicleId);

    /** One query for many vehicles; the vehicle join makes row-level security apply. */
    List<StoredTelemetry> findByVehicleIds(Collection<UUID> vehicleIds);
}
