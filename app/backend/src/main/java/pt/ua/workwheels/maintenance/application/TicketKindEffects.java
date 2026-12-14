package pt.ua.workwheels.maintenance.application;

import pt.ua.workwheels.maintenance.domain.Ticket;

/**
 * What starting or resolving a ticket does beyond the ticket itself (WW-33, the hooks of the WW-35
 * workflow). Both run inside the transition's transaction, holding the vehicle's maintenance lock
 * and after the new status is written; an exception rolls the whole transition back. A repeat of a
 * step already done never reaches them.
 */
public interface TicketKindEffects {
    TicketKindEffects NONE = new TicketKindEffects() {};

    default void onStart(Ticket ticket) {}

    default void onResolve(Ticket ticket) {}
}
