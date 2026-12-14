package pt.ua.workwheels.maintenance.domain;

/** WW-33 (FR-008): a relocation cannot start while the vehicle has an unfinished booking. */
public class VehicleHasBookingsException extends RuntimeException {
    public VehicleHasBookingsException() {
        super("The vehicle has a booking that has not ended");
    }
}
