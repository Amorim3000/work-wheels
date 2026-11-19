package pt.ua.workwheels.fleet.domain;

public class VehicleIdentifierTakenException extends RuntimeException {
    public VehicleIdentifierTakenException() {
        super("Another vehicle already has this identifier");
    }
}
