package pt.ua.workwheels.maintenance.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * One row of a ticket's history (WW-35 AC5): the change that produced {@code ticketVersion}, its
 * author and time, and the assignee, priority and blocking flag after it. {@code priority} and
 * {@code blocking} are null only in an {@code OPENED} row back-filled for a ticket that had already
 * changed before the history existed (W35-D4). There is at most one row per ticket version (AC4).
 */
public record TicketEvent(
        UUID ticketId,
        long ticketVersion,
        TicketEventType type,
        TicketStatus fromStatus,
        TicketStatus toStatus,
        String actor,
        Instant occurredAt,
        String assigneeSubject,
        Priority priority,
        Boolean blocking) {

    /** The row describing {@code change}, which produced {@code saved}. */
    public static TicketEvent of(Ticket saved, TicketChange change) {
        return new TicketEvent(
                saved.id(),
                saved.version(),
                change.type(),
                change.fromStatus(),
                saved.status(),
                change.actor(),
                change.occurredAt(),
                saved.assigneeSubject(),
                saved.priority(),
                saved.blocking());
    }

    /** The opening of a ticket: by its author, at its creation time. */
    public static TicketChange opening(Ticket ticket) {
        return new TicketChange(
                TicketEventType.OPENED, null, ticket.createdBy(), ticket.createdAt());
    }
}
