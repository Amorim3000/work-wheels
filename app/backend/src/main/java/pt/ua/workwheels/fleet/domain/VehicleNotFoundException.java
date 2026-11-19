package pt.ua.workwheels.fleet.domain;

/** Extends NoSuchElementException so other modules can catch it without importing fleet.domain. */
public class VehicleNotFoundException extends java.util.NoSuchElementException {
    public VehicleNotFoundException() {
        super("Vehicle not found");
    }
}
