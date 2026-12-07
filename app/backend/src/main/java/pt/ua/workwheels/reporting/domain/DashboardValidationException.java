package pt.ua.workwheels.reporting.domain;

/** A filter value that cannot be applied (422); {@code field} names the query parameter. */
public class DashboardValidationException extends RuntimeException {
    private final String field;

    public DashboardValidationException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
