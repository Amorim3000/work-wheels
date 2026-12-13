package pt.ua.workwheels.fleet.domain;

/** A vehicle with unresolved tickets does not leave its organization (Q16, for PO confirmation). */
public class VehicleHasUnresolvedTicketsException extends RuntimeException {
    public VehicleHasUnresolvedTicketsException() {
        super("The vehicle has unresolved maintenance tickets");
    }
}
