package pt.ua.workwheels.reporting.domain;

/** The client filter names no client organization (404). */
public class UnknownClientException extends RuntimeException {
    public UnknownClientException() {
        super("No client organization has this id");
    }
}
