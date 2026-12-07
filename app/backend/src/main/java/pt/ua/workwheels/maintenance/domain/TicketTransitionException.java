package pt.ua.workwheels.maintenance.domain;

/** WW-35 AC3: the ticket's current status does not allow the requested one. */
public class TicketTransitionException extends RuntimeException {
    private final TicketStatus currentStatus;

    public TicketTransitionException(TicketStatus currentStatus, TicketStatus requested) {
        super("A ticket that is " + currentStatus + " cannot become " + requested);
        this.currentStatus = currentStatus;
    }

    public TicketStatus currentStatus() {
        return currentStatus;
    }
}
