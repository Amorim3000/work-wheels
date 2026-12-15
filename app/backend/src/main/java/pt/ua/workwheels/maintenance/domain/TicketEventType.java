package pt.ua.workwheels.maintenance.domain;

/** The kinds of change kept in a ticket's history (WW-35, W35-D4). */
public enum TicketEventType {
    OPENED,
    ASSIGNED,
    ESCALATED,
    IN_PROGRESS,
    RESOLVED
}
