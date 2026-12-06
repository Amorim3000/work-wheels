package pt.ua.workwheels.maintenance.application;

import pt.ua.workwheels.maintenance.domain.Ticket;

/** {@code created} is false when an unresolved ticket for the same vehicle and category existed. */
public record OpenResult(Ticket ticket, boolean created) {}
