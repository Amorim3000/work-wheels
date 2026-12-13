package pt.ua.workwheels.maintenance.domain;

/** WW-33 (Q6): the vehicle already has an unresolved relocation with another route. */
public class RelocationAlreadyOpenException extends RuntimeException {
    public RelocationAlreadyOpenException() {
        super("The vehicle already has an unresolved relocation with another route");
    }
}
