package pt.ua.workwheels.fleet.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One append-only history entry (FR-010). {@code actorSubject} null means the system.
 *
 * @param organizationId the organization at the time of the change; for DEALLOCATED, the one the
 *     vehicle leaves, so that it keeps seeing the entry
 */
public record LifecycleTransition(
        UUID vehicleId,
        long vehicleVersion,
        UUID organizationId,
        Instant changedAt,
        String actorSubject,
        UUID ticketId,
        LifecycleCause cause,
        VehicleState fromState,
        VehicleState toState,
        Boolean fromActive,
        boolean toActive) {

    /** True when the change is one the history records: state, activation flag or organization. */
    public static boolean recorded(Vehicle before, Vehicle after) {
        return before.state() != after.state()
                || before.active() != after.active()
                || !Objects.equals(before.organizationId(), after.organizationId());
    }

    /** {@code before} is null for the initial entry of a new vehicle. */
    public static LifecycleTransition of(
            Vehicle before,
            Vehicle after,
            LifecycleCause cause,
            String actorSubject,
            UUID ticketId,
            Instant changedAt) {
        return new LifecycleTransition(
                after.id(),
                after.version(),
                cause == LifecycleCause.DEALLOCATED && before != null
                        ? before.organizationId()
                        : after.organizationId(),
                changedAt,
                actorSubject,
                ticketId,
                cause,
                before == null ? null : before.state(),
                after.state(),
                before == null ? null : before.active(),
                after.active());
    }
}
