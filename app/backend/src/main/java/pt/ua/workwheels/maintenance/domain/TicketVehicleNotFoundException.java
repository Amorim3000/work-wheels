package pt.ua.workwheels.maintenance.domain;

public class TicketVehicleNotFoundException extends RuntimeException {
    public TicketVehicleNotFoundException() {
        super("Vehicle not found");
    }
}
