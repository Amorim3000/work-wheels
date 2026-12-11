package pt.ua.workwheels.maintenance.domain;

/** BR6: raised by the repository when the database refuses a second unresolved ticket. */
public class UnresolvedTicketExistsException extends RuntimeException {
    public UnresolvedTicketExistsException() {
        super("An unresolved ticket already exists for this vehicle and fault category");
    }
}
