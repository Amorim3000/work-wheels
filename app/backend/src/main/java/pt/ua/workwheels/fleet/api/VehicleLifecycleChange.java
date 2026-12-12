package pt.ua.workwheels.fleet.api;

import java.time.Instant;
import java.util.UUID;

/**
 * One history entry (C3). States are plain names, as in {@link VehicleSnapshot}. REGISTER and
 * BASELINE entries have no previous values.
 */
public record VehicleLifecycleChange(
        UUID vehicleId,
        UUID organizationId,
        long vehicleVersion,
        Instant changedAt,
        ActorKind actorKind,
        String actorSubject,
        UUID ticketId,
        String cause,
        String fromState,
        String toState,
        Boolean fromActive,
        boolean toActive) {
    public enum ActorKind {
        USER,
        SYSTEM
    }
}
