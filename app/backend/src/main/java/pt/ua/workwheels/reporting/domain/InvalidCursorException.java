package pt.ua.workwheels.reporting.domain;

/** A history cursor that was altered, or issued for another subject or organization. */
public class InvalidCursorException extends RuntimeException {
    public InvalidCursorException(String message) {
        super(message);
    }
}
