package pt.ua.workwheels.telemetry.domain;

import java.time.Instant;
import java.util.UUID;

public record StoredTelemetry(UUID vehicleId, VehicleObservation observation, Instant receivedAt) {}
