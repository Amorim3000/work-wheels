package pt.ua.workwheels.maintenance.domain;

public class NotATechnicianException extends RuntimeException {
    public NotATechnicianException() {
        super("The assignee is not a technician");
    }
}
