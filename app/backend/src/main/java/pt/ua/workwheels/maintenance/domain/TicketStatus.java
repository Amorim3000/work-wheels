package pt.ua.workwheels.maintenance.domain;

/**
 * WW-116 reaches OPEN and ASSIGNED; WW-35 adds IN_PROGRESS and RESOLVED ({@link Ticket#startWork},
 * {@link Ticket#resolve}).
 */
public enum TicketStatus {
    OPEN,
    ASSIGNED,
    IN_PROGRESS,
    RESOLVED
}
