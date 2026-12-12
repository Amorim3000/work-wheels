package pt.ua.workwheels.fleet.api;

import java.time.Instant;
import java.util.UUID;

/**
 * One history entry (C3). States are plain names, as in {@link VehicleSnapshot}. REGISTER and
 * BASELINE entries have no previous values.
 *
 * <p>{@code organizationId} is the organization the entry belongs to, not necessarily one the
 * vehicle is still allocated to: a DEALLOCATED entry keeps the organization the vehicle left. Use
 * {@link #allocatedOrganizationId} to know who has the vehicle from {@code changedAt} on.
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

    public boolean endsAllocation() {
        return "DEALLOCATED".equals(cause);
    }

    /** Who has the vehicle after this change; null when nobody does (pool or removed). */
    public UUID allocatedOrganizationId() {
        return endsAllocation() ? null : organizationId;
    }
}
