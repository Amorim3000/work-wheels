package pt.ua.workwheels.maintenance.domain;

import java.time.Instant;

/**
 * What a change of a ticket is, by whom and when; the repository stores it next to the version the
 * change produced. {@code fromStatus} is null only for {@link TicketEventType#OPENED}.
 */
public record TicketChange(
        TicketEventType type, TicketStatus fromStatus, String actor, Instant occurredAt) {
    public TicketChange {
        if (type == null || actor == null || actor.isBlank() || occurredAt == null) {
            throw new IllegalArgumentException("A ticket change needs a type, an actor and a time");
        }
        if ((fromStatus == null) != (type == TicketEventType.OPENED)) {
            throw new IllegalArgumentException("Only an opening has no previous status");
        }
    }
}
