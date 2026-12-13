package pt.ua.workwheels.organization.domain;

public class HubNotFoundException extends RuntimeException {
    public HubNotFoundException() {
        super("Hub not found");
    }
}
