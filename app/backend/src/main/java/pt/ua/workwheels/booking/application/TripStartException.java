package pt.ua.workwheels.booking.application;

public class TripStartException extends RuntimeException {
    private final String code;

    public TripStartException(String code) {
        super(code);
        this.code = code;
    }

    public TripStartException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
