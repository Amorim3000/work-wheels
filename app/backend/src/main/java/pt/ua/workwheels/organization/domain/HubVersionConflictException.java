package pt.ua.workwheels.organization.domain;

public class HubVersionConflictException extends RuntimeException {
    public HubVersionConflictException() {
        super("The hub was changed by someone else; reload and retry");
    }
}
