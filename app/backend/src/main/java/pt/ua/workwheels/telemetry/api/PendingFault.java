package pt.ua.workwheels.telemetry.api;

import java.time.Instant;
import java.util.UUID;

/**
 * A fault that telemetry recorded and that has no ticket yet (WW-28, decision E2). The category and
 * severity come from the fault catalogue; an unlisted code is {@code UNKNOWN} and blocking.
 */
public record PendingFault(
        UUID vehicleId,
        String faultCategory,
        String faultCode,
        boolean blocking,
        String hubId,
        Instant observedAt,
        int attempts) {}
