package pt.ua.workwheels.maintenance.domain;

/** Decision D4: a retired vehicle is out of the fleet for good, so no ticket is opened for it. */
public class VehicleRetiredException extends RuntimeException {
    public VehicleRetiredException() {
        super("A retired vehicle cannot have a maintenance ticket");
    }
}
