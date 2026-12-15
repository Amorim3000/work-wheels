package pt.ua.workwheels.booking.application;

import pt.ua.workwheels.booking.domain.BookingRefusalCode;

public class BookingRefusalException extends RuntimeException {
    private final BookingRefusalCode code;
    private final AvailabilityService.Alternatives alternatives;

    public BookingRefusalException(
            BookingRefusalCode code, String detail, AvailabilityService.Alternatives alternatives) {
        super(detail);
        this.code = code;
        this.alternatives = alternatives;
    }

    public BookingRefusalCode code() {
        return code;
    }

    public AvailabilityService.Alternatives alternatives() {
        return alternatives;
    }
}
