package pt.ua.workwheels.fleet.domain;

public class VehicleTypeLockedException extends RuntimeException {
    public VehicleTypeLockedException() {
        super("The type can only change while the vehicle is AVAILABLE");
    }
}
