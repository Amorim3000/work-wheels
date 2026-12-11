package pt.ua.workwheels.maintenance.domain;

/** A ticket after a status change, with the change to record in its history. */
public record TicketTransition(Ticket ticket, TicketChange change) {}
