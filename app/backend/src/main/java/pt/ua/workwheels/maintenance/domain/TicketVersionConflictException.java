package pt.ua.workwheels.maintenance.domain;

public class TicketVersionConflictException extends RuntimeException {
    private final long currentVersion;

    public TicketVersionConflictException(long currentVersion) {
        super("The ticket was changed by someone else");
        this.currentVersion = currentVersion;
    }

    public long currentVersion() {
        return currentVersion;
    }
}
