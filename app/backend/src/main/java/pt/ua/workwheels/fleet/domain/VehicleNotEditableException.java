package pt.ua.workwheels.fleet.domain;

public class VehicleNotEditableException extends RuntimeException {
    public VehicleNotEditableException() {
        super("A retired vehicle cannot be edited");
    }
}
