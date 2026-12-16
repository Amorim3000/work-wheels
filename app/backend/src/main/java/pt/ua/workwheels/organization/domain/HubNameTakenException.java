package pt.ua.workwheels.organization.domain;

public class HubNameTakenException extends RuntimeException {
    public HubNameTakenException() {
        super("A hub with this name already exists in the organization");
    }
}
