package pt.ua.workwheels.maintenance.application;

import pt.ua.workwheels.maintenance.domain.Ticket;

/**
 * {@code created} is false when an unresolved ticket for the same vehicle and category existed;
 * {@code escalated} is true when that repeated request made it stricter (decision D8).
 */
public record OpenResult(Ticket ticket, boolean created, boolean escalated) {}
