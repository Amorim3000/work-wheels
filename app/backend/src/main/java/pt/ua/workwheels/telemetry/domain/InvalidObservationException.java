package pt.ua.workwheels.telemetry.domain;

public class InvalidObservationException extends RuntimeException {
    public InvalidObservationException(String reason) {
        super(reason);
    }
}
