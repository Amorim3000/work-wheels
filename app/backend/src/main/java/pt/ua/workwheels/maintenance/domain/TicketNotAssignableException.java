package pt.ua.workwheels.maintenance.domain;

/** Decision D5: a ticket can be (re)assigned until work starts. */
public class TicketNotAssignableException extends RuntimeException {
    public TicketNotAssignableException() {
        super("A ticket that is in progress or resolved cannot be assigned");
    }
}
