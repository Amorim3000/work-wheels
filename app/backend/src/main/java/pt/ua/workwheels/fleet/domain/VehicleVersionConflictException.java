package pt.ua.workwheels.fleet.domain;

public class VehicleVersionConflictException extends RuntimeException {
    public VehicleVersionConflictException() {
        super("The vehicle was changed by someone else");
    }
}
