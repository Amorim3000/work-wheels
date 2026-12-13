package pt.ua.workwheels.booking.application;

public class BookingNotFoundException extends RuntimeException {
    private final String code;

    public BookingNotFoundException(String code, String detail) {
        super(detail);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
