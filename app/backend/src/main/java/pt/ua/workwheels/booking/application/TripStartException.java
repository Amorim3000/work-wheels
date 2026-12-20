package pt.ua.workwheels.booking.application;

public class TripStartException extends RuntimeException {
    private final String code;
    private java.util.UUID bookingId;
    private java.time.Instant canRetryUntil;
    private Integer retryAfterSeconds;

    public TripStartException(String code) {
        super(code);
        this.code = code;
    }

    public TripStartException(String code, String message) {
        super(message);
        this.code = code;
    }

    public TripStartException withPaymentRetry(
            java.util.UUID id, java.time.Instant until, Integer after) {
        this.bookingId = id;
        this.canRetryUntil = until;
        this.retryAfterSeconds = after;
        return this;
    }

    public java.util.UUID bookingId() {
        return bookingId;
    }

    public java.time.Instant canRetryUntil() {
        return canRetryUntil;
    }

    public Integer retryAfterSeconds() {
        return retryAfterSeconds;
    }

    public String code() {
        return code;
    }
}
